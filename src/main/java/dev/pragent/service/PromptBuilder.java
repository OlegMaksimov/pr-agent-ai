package dev.pragent.service;

import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.Prompt;
import dev.pragent.domain.PullRequestInfo;

/**
 * Сервис сборки системного и пользовательского промптов для отправки в LLM (FT-06).
 * <p>
 * Формирует строгую инструкцию для модели выступать в роли Senior Backend &amp; AppSec Reviewer
 * и возвращать ответ исключительно в формате JSON заданной схемы.
 */
public class PromptBuilder {

    /**
     * Создаёт экземпляр сборщика промптов {@link PromptBuilder}.
     */
    public PromptBuilder() {
    }

    /**
     * Собирает {@link Prompt} (System + User) на основе метаданных PR и подготовленного диффа.
     *
     * @param prInfo        метаданные Pull Request (номер, заголовок, автор, ветки)
     * @param sanitizedBody описание Pull Request после маскирования секретов
     * @param preparedDiff  подготовленный дифф со списком включённых файлов и их патчами
     * @return готовый к отправке в {@link dev.pragent.port.LlmClient} объект {@link Prompt}
     */
    public Prompt build(PullRequestInfo prInfo, String sanitizedBody, PreparedDiff preparedDiff) {
        throw new UnsupportedOperationException("TODO: Gate 4");
    }
}
