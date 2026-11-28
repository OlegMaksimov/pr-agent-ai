package dev.pragent.service;

import dev.pragent.domain.Config;
import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.Prompt;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.domain.ReviewResult;
import dev.pragent.domain.RunReport;
import dev.pragent.port.GitHubApi;
import dev.pragent.port.LlmClient;

import java.util.List;
import java.util.Optional;

/**
 * Главный оркестратор доменного ядра PR Review AI-агента (Hexagonal Architecture, Dependency Inversion).
 * <p>
 * Координирует весь жизненный цикл проверки Pull Request:
 * <ol>
 *     <li>Загружает метаданные PR через порт {@link GitHubApi} и пропускает черновые PR ({@code isDraft == true}, FT-02).</li>
 *     <li>Загружает файлы PR и подготавливает дифф через {@link DiffPreparer} (детекция {@code .gitignore}-шума, фильтрация тривиальных DTO, лимиты, маскирование секретов).</li>
 *     <li>Собирает промпт ({@link PromptBuilder}), вызывает порт {@link LlmClient} и парсит ответ ({@link ReviewParser}).</li>
 *     <li>Формирует единый сводный комментарий ({@link CommentFormatter}) и идемпотентно публикует/обновляет его в GitHub (либо возвращает локально в режиме {@code --dry-run}).</li>
 *     <li>Обеспечивает политику Fail-Open (NFT-03): любые сбои сети/LLM/парсинга перехватываются и упаковываются в {@link RunReport} со статусом {@code FAILED}.</li>
 * </ol>
 */
public class ReviewService {

    /** Выходной порт для чтения данных PR и публикации сводного комментария в GitHub. */
    private final GitHubApi gitHubApi;

    /** Выходной порт для генерации код-ревью с помощью LLM. */
    private final LlmClient llmClient;

    /** Сервис классификации, фильтрации и ограничения бюджета диффа. */
    private final DiffPreparer diffPreparer;

    /** Сервис маскирования секретов в тексте описания PR и патчах. */
    private final SecretRedactor secretRedactor;

    /** Сервис сборки системного и пользовательского промптов. */
    private final PromptBuilder promptBuilder;

    /** Сервис парсинга JSON-ответа от LLM и объединения замечаний. */
    private final ReviewParser reviewParser;

    /** Сервис генерации итогового Markdown-комментария со скрытым маркером. */
    private final CommentFormatter commentFormatter;

    /**
     * Создаёт оркестратор {@link ReviewService} со всеми необходимыми портами и доменными сервисами.
     *
     * @param gitHubApi        реализация порта GitHub API
     * @param llmClient        реализация порта клиента LLM
     * @param diffPreparer     сервис подготовки диффа
     * @param secretRedactor   сервис маскирования секретов
     * @param promptBuilder    сборщик промптов
     * @param reviewParser     парсер ответа LLM
     * @param commentFormatter форматер Markdown-комментария
     */
    public ReviewService(
            GitHubApi gitHubApi,
            LlmClient llmClient,
            DiffPreparer diffPreparer,
            SecretRedactor secretRedactor,
            PromptBuilder promptBuilder,
            ReviewParser reviewParser,
            CommentFormatter commentFormatter
    ) {
        this.gitHubApi = gitHubApi;
        this.llmClient = llmClient;
        this.diffPreparer = diffPreparer;
        this.secretRedactor = secretRedactor;
        this.promptBuilder = promptBuilder;
        this.reviewParser = reviewParser;
        this.commentFormatter = commentFormatter;
    }

    /**
     * Запускает полный цикл автоматического ревью Pull Request согласно переданной конфигурации.
     *
     * @param config конфигурация запуска
     * @return итоговый отчёт {@link RunReport} со статусом выполнения и сформированным Markdown
     */
    public RunReport runReview(Config config) {
        try {
            PullRequestInfo prInfo = gitHubApi.getPullRequest(config.repo(), config.prNumber());
            if (prInfo.isDraft()) {
                return new RunReport(
                        RunReport.RunStatus.SKIPPED,
                        "Черновой Pull Request (Draft) пропущен",
                        null,
                        null,
                        null,
                        false
                );
            }

            List<PullRequestFile> rawFiles = gitHubApi.getPullRequestFiles(config.repo(), config.prNumber());
            PreparedDiff preparedDiff = diffPreparer.prepare(rawFiles, config);

            if (preparedDiff.includedFiles().isEmpty() && preparedDiff.localFindings().isEmpty()) {
                return new RunReport(
                        RunReport.RunStatus.SKIPPED,
                        "Нет релевантных файлов с бизнес-логикой для ревью",
                        null,
                        null,
                        null,
                        false
                );
            }

            ReviewResult reviewResult = evaluateReviewResult(prInfo, preparedDiff);
            String markdownBody = commentFormatter.format(prInfo, preparedDiff, reviewResult);

            if (config.dryRun()) {
                return new RunReport(
                        RunReport.RunStatus.DRY_RUN_SUCCESS,
                        "Ревью выполнено в режиме --dry-run без публикации в GitHub",
                        reviewResult,
                        markdownBody,
                        null,
                        false
                );
            }

            return publishOrUpdateComment(config, reviewResult, markdownBody);
        } catch (Exception e) {
            return new RunReport(
                    RunReport.RunStatus.FAILED,
                    "Fail-Open: ошибка при выполнении ревью: " + e.getMessage(),
                    null,
                    null,
                    null,
                    false
            );
        }
    }

    /**
     * Формирует {@link ReviewResult}: если после фильтрации есть файлы для LLM — маскирует описание PR,
     * собирает промпт, вызывает {@link LlmClient} и объединяет ответ с локальными замечаниями;
     * если файлов для LLM нет, но есть локальные замечания (например, по {@code .gitignore}-шуму) —
     * строит результат только из локальных замечаний без сетевого вызова LLM.
     *
     * @param prInfo       метаданные Pull Request
     * @param preparedDiff подготовленный дифф
     * @return итоговый {@link ReviewResult}
     */
    private ReviewResult evaluateReviewResult(PullRequestInfo prInfo, PreparedDiff preparedDiff) {
        if (preparedDiff.includedFiles().isEmpty()) {
            return reviewParser.fromLocalFindingsOnly(preparedDiff.localFindings());
        }
        String sanitizedBody = secretRedactor.redactText(prInfo.body());
        Prompt prompt = promptBuilder.build(prInfo, sanitizedBody, preparedDiff);
        String rawLlmResponse = llmClient.generateReview(prompt);
        return reviewParser.parseAndMerge(rawLlmResponse, preparedDiff.localFindings());
    }

    /**
     * Выполняет идемпотентную публикацию (Upsert) сводного комментария в GitHub PR (FT-08, NFT-05):
     * ищет существующий комментарий с маркером {@link CommentFormatter#COMMENT_MARKER} и обновляет его ({@code PATCH}),
     * либо создаёт новый комментарий ({@code POST}).
     *
     * @param config       конфигурация запуска
     * @param reviewResult результат ревью
     * @param markdownBody готовый Markdown-текст комментария
     * @return отчёт {@link RunReport} со статусом {@link RunReport.RunStatus#PUBLISHED}
     */
    private RunReport publishOrUpdateComment(Config config, ReviewResult reviewResult, String markdownBody) {
        List<IssueComment> existingComments = gitHubApi.listIssueComments(config.repo(), config.prNumber());
        Optional<IssueComment> existingBotComment = existingComments.stream()
                .filter(c -> c.body() != null && c.body().contains(CommentFormatter.COMMENT_MARKER))
                .findFirst();

        if (existingBotComment.isPresent()) {
            long commentId = existingBotComment.get().id();
            gitHubApi.updateIssueComment(config.repo(), commentId, markdownBody);
            return new RunReport(
                    RunReport.RunStatus.PUBLISHED,
                    "Обновлён существующий сводный комментарий ревью",
                    reviewResult,
                    markdownBody,
                    commentId,
                    true
            );
        }

        IssueComment created = gitHubApi.createIssueComment(config.repo(), config.prNumber(), markdownBody);
        return new RunReport(
                RunReport.RunStatus.PUBLISHED,
                "Опубликован новый сводный комментарий ревью",
                reviewResult,
                markdownBody,
                created.id(),
                false
        );
    }
}
