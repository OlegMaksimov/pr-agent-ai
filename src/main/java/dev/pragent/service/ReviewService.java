package dev.pragent.service;

import dev.pragent.domain.Config;
import dev.pragent.domain.RunReport;
import dev.pragent.port.GitHubApi;
import dev.pragent.port.LlmClient;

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
        throw new UnsupportedOperationException("TODO: Gate 4");
    }
}
