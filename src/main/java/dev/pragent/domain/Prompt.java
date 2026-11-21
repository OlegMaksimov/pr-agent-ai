package dev.pragent.domain;

/**
 * Сформированный запрос (промпт) для отправки в OpenAI-совместимую LLM (FT-06).
 *
 * @param systemPrompt системная инструкция, задающая роль Senior Backend Reviewer, критерии проверки и схему JSON-ответа
 * @param userPrompt   пользовательский промпт, содержащий метаданные PR и замаскированные unified diff патчи файлов
 */
public record Prompt(
        String systemPrompt,
        String userPrompt
) {
}
