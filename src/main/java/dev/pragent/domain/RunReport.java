package dev.pragent.domain;

/**
 * Итоговый отчёт о прогоне PR Review AI-агента (FT-02, FT-08, NFT-03).
 *
 * @param status                 финальный статус выполнения ({@link RunStatus})
 * @param reason                 пояснение к статусу (например, причина пропуска {@code SKIPPED} или текст ошибки при {@code FAILED})
 * @param reviewResult           структурированный результат ревью (может быть {@code null} при {@code SKIPPED} или {@code FAILED})
 * @param formattedMarkdown      сгенерированный Markdown-текст сводного комментария (может быть {@code null} при {@code SKIPPED} или {@code FAILED})
 * @param commentId              ID созданного или обновлённого комментария в GitHub (только для статуса {@link RunStatus#PUBLISHED})
 * @param updatedExistingComment {@code true}, если был обновлён существующий комментарий бота (PATCH), {@code false} при создании нового (POST)
 */
public record RunReport(
        RunStatus status,
        String reason,
        ReviewResult reviewResult,
        String formattedMarkdown,
        Long commentId,
        boolean updatedExistingComment
) {
    /**
     * Статус завершения работы агента.
     */
    public enum RunStatus {
        /** Ревью успешно выполнено, сводный комментарий создан или обновлён в GitHub PR. */
        PUBLISHED,
        /** Ревью успешно выполнено в режиме {@code --dry-run} без публикации в GitHub. */
        DRY_RUN_SUCCESS,
        /** Проверка пропущена (например, черновой Draft PR или отсутствие релевантных файлов после фильтрации). */
        SKIPPED,
        /** Произошла ошибка обращения к внешнему API или парсинга ответа LLM (отработал механизм Fail-Open). */
        FAILED
    }
}
