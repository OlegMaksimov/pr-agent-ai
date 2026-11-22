package dev.pragent.service;

import dev.pragent.domain.Prompt;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты сборщика промптов {@link PromptBuilder} (FT-06).
 */
class PromptBuilderTest {

    private final PromptBuilder promptBuilder = new PromptBuilder();
    private final PullRequestInfo samplePr = TestFixtures.activePr("Add payment processing endpoint", "Original body");

    @Test
    @DisplayName("TC-15 [FT-06]: Сборка System Prompt (JSON-схема + AppSec) и User Prompt (метаданные PR + патчи)")
    void shouldBuildSystemAndUserPromptsWithAppSecInstructionsAndSanitizedDiffs() {
        Prompt prompt = promptBuilder.build(samplePr, "Sanitized PR description", TestFixtures.samplePreparedDiff());

        assertThat(prompt.systemPrompt()).contains("JSON", "summary", "verdict", "findings", "SECURITY");
        assertThat(prompt.userPrompt()).contains(
                "Add payment processing endpoint",
                "Sanitized PR description",
                "src/OrderService.java",
                "stmt.execute(sql)"
        );
    }
}
