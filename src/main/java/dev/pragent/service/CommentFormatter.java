package dev.pragent.service;

import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.domain.ReviewResult;

/**
 * Сервис форматирования результата ревью в единый сводный Markdown-комментарий для GitHub PR (FT-08, NFT-05).
 * <p>
 * Включает в начало комментария скрытый HTML-маркер {@link #COMMENT_MARKER}, который позволяет
 * идемпотентно находить и обновлять ({@code PATCH}) ранее опубликованный комментарий бота при новых коммитах.
 */
public class CommentFormatter {

    /** Скрытый HTML-маркер для идемпотентного поиска комментария агента в ленте Pull Request (NFT-05). */
    public static final String COMMENT_MARKER = "<!-- ai-pr-review-agent -->";

    /**
     * Создаёт экземпляр форматера Markdown-комментариев {@link CommentFormatter}.
     */
    public CommentFormatter() {
    }

    /**
     * Форматирует результат анализа в читаемый Markdown-документ с вердиктом, резюме,
     * сгруппированными по критичности замечаниями и статистикой проверенных/пропущенных файлов.
     *
     * @param prInfo       метаданные проверяемого Pull Request
     * @param preparedDiff статистика подготовки диффа (включённые/пропущенные файлы, обрезка, замаскированные секреты)
     * @param reviewResult итоговый результат ревью с вердиктом и списком замечаний
     * @return готовая Markdown-строка, начинающаяся с {@link #COMMENT_MARKER}
     */
    public String format(PullRequestInfo prInfo, PreparedDiff preparedDiff, ReviewResult reviewResult) {
        throw new UnsupportedOperationException("TODO: Gate 4");
    }
}
