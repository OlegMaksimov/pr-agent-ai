package dev.pragent.domain;

/**
 * Представление комментария в ленте обсуждения Pull Request (Issue Comment в терминах GitHub API) (FT-08, NFT-05).
 * Используется для поиска существующего комментария бота по маркеру и его идемпотентного обновления (Upsert).
 *
 * @param id     уникальный идентификатор комментария в GitHub
 * @param body   Markdown-текст комментария
 * @param author логин пользователя или бота, оставившего комментарий
 */
public record IssueComment(
        long id,
        String body,
        String author
) {
}
