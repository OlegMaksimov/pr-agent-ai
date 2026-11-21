package dev.pragent.port;

import dev.pragent.domain.Prompt;

/**
 * Выходной порт (Driven Port) для обращения к большой языковой модели (LLM) (Hexagonal Architecture).
 * <p>
 * Поддерживает паттерн Strategy: в боевом режиме используется адаптер к OpenAI-совместимому API,
 * в режиме {@code --dry-run} без ключей — детерминированный {@code StubLlmClient},
 * а в TDD-тестах — In-Memory Fake.
 */
public interface LlmClient {

    /**
     * Отправляет подготовленный промпт (System + User) в LLM и возвращает сырой текстовый ответ
     * (ожидается JSON со структурой ревью согласно схеме из системного промпта).
     *
     * @param prompt сформированный запрос {@link Prompt} с замаскированными секретами
     * @return строковый ответ от LLM
     */
    String generateReview(Prompt prompt);
}
