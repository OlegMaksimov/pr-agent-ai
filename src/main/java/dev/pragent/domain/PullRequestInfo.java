package dev.pragent.domain;

/**
 * Метаданные Pull Request, полученные из GitHub REST API (FT-02, FT-06).
 *
 * @param number  номер Pull Request в репозитории
 * @param title   заголовок Pull Request
 * @param body    описание (тело) Pull Request, заполненное автором (может быть пустым или {@code null})
 * @param author  логин автора Pull Request на GitHub
 * @param isDraft {@code true}, если PR находится в статусе черновика (Draft PR пропускаются согласно FT-02)
 * @param baseRef имя целевой ветки (например, {@code main} или {@code master})
 * @param headRef имя исходной ветки с изменениями контрибьютора
 * @param headSha SHA-хэш последнего коммита в ветке {@code headRef}
 */
public record PullRequestInfo(
        int number,
        String title,
        String body,
        String author,
        boolean isDraft,
        String baseRef,
        String headRef,
        String headSha
) {
}
