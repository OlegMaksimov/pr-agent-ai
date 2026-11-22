package dev.pragent.service;

import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты форматера единого сводного Markdown-комментария {@link CommentFormatter} (FT-08, NFT-05).
 */
class CommentFormatterTest {

    private final CommentFormatter formatter = new CommentFormatter();

    @Test
    @DisplayName("TC-19 [FT-08, NFT-05]: Форматирование единого комментария со скрытым маркером <!-- ai-pr-review-agent --> и статистикой")
    void shouldFormatSingleSummaryCommentWithIdempotentMarkerAndStatistics() {
        String markdown = formatter.format(
                TestFixtures.activePr("Refactor order service", "Body"),
                TestFixtures.samplePreparedDiff(),
                TestFixtures.sampleReviewResultWithBug()
        );

        assertThat(markdown)
                .startsWith(CommentFormatter.COMMENT_MARKER)
                .contains(
                        "REQUEST_CHANGES",
                        "Требуется исправить обработку транзакций.",
                        "src/OrderService.java",
                        "45",
                        "Отсутствует проверка на null",
                        "src/OrderDto.java"
                );
    }
}
