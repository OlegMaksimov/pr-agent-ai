package dev.pragent.service;

import dev.pragent.domain.ReviewResult;
import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты устойчивого парсера ответа LLM {@link ReviewParser} (FT-03, FT-05, FT-07).
 */
class ReviewParserTest {

    private final ReviewParser reviewParser = new ReviewParser();
    private final ReviewResult.Finding gitignoreFinding = TestFixtures.gitignoreFinding("build/libs/app.jar");

    @Test
    @DisplayName("TC-16 [FT-07]: Парсинг чистого валидного JSON от LLM в ReviewResult")
    void shouldParseCleanValidJsonFromLlm() {
        ReviewResult result = reviewParser.parse(TestFixtures.SQL_INJECTION_LLM_JSON);

        assertThat(result.verdict()).isEqualTo(ReviewResult.Verdict.REQUEST_CHANGES);
        assertThat(result.summary()).contains("SQL-инъекция");
        assertThat(result.findings()).singleElement().satisfies(finding -> {
            assertThat(finding.severity()).isEqualTo(ReviewResult.Severity.CRITICAL);
            assertThat(finding.category()).isEqualTo(ReviewResult.Category.SECURITY);
            assertThat(finding.file()).isEqualTo("src/PaymentService.java");
            assertThat(finding.line()).isEqualTo(18);
        });
    }

    @Test
    @DisplayName("TC-17 [FT-07]: Извлечение JSON из Markdown-обёртки ```json ... ``` и окружающего текста")
    void shouldExtractJsonFromMarkdownCodeFenceAndSurroundingText() {
        ReviewResult result = reviewParser.parse(TestFixtures.MARKDOWN_WRAPPED_APPROVE_JSON);

        assertThat(result.verdict()).isEqualTo(ReviewResult.Verdict.APPROVE);
        assertThat(result.summary()).isEqualTo("Код чистый, замечаний нет.");
        assertThat(result.findings()).isEmpty();
    }

    @Test
    @DisplayName("TC-18 [FT-03, FT-05, FT-07]: Объединение ответа LLM с локальными замечаниями (.gitignore-шум) и повышение вердикта")
    void shouldMergeLlmFindingsWithLocalFindingsAndEscalateVerdict() {
        ReviewResult merged = reviewParser.parseAndMerge(TestFixtures.CLEAN_APPROVE_JSON, List.of(gitignoreFinding));
        ReviewResult localOnly = reviewParser.fromLocalFindingsOnly(List.of(gitignoreFinding));

        assertThat(merged.findings()).containsExactly(gitignoreFinding);
        assertThat(merged.verdict()).isEqualTo(ReviewResult.Verdict.REQUEST_CHANGES);
        assertThat(localOnly.verdict()).isEqualTo(ReviewResult.Verdict.REQUEST_CHANGES);
    }
}
