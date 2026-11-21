package dev.pragent.port;

import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;

import java.util.List;

/**
 * Выходной порт (Driven Port) для взаимодействия с GitHub REST API (Hexagonal Architecture).
 * <p>
 * Изолирует доменное ядро от деталей HTTP-протокола и позволяет легко подменять
 * боевой HTTP-адаптер на In-Memory Fake в модульных тестах.
 */
public interface GitHubApi {

    /**
     * Загружает метаданные Pull Request (заголовок, описание, статус черновика {@code isDraft}, ветки).
     *
     * @param repo     полное имя репозитория в формате {@code owner/name}
     * @param prNumber номер Pull Request
     * @return метаданные {@link PullRequestInfo}
     */
    PullRequestInfo getPullRequest(String repo, int prNumber);

    /**
     * Загружает список всех изменённых файлов и их текстовые unified diff патчи для указанного Pull Request.
     *
     * @param repo     полное имя репозитория в формате {@code owner/name}
     * @param prNumber номер Pull Request
     * @return список изменённых файлов {@link PullRequestFile}
     */
    List<PullRequestFile> getPullRequestFiles(String repo, int prNumber);

    /**
     * Возвращает список комментариев в ленте обсуждения Pull Request (Issue Comments)
     * для поиска ранее опубликованного комментария агента по скрытому HTML-маркеру (FT-08, NFT-05).
     *
     * @param repo     полное имя репозитория в формате {@code owner/name}
     * @param prNumber номер Pull Request
     * @return список существующих комментариев {@link IssueComment}
     */
    List<IssueComment> listIssueComments(String repo, int prNumber);

    /**
     * Создаёт новый сводный комментарий с результатами AI-ревью в Pull Request ({@code HTTP POST}).
     *
     * @param repo     полное имя репозитория в формате {@code owner/name}
     * @param prNumber номер Pull Request
     * @param body     сформированный Markdown-текст комментария со скрытым маркером
     * @return созданный комментарий {@link IssueComment} с присвоенным идентификатором
     */
    IssueComment createIssueComment(String repo, int prNumber, String body);

    /**
     * Обновляет существующий сводный комментарий агента в Pull Request ({@code HTTP PATCH})
     * для обеспечения идемпотентности при повторных коммитах (FT-08, NFT-05).
     *
     * @param repo      полное имя репозитория в формате {@code owner/name}
     * @param commentId идентификатор ранее созданного комментария агента
     * @param body      новый Markdown-текст комментария
     * @return обновлённый комментарий {@link IssueComment}
     */
    IssueComment updateIssueComment(String repo, long commentId, String body);
}
