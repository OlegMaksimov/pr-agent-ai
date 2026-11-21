package dev.pragent.service;

import dev.pragent.domain.ReviewResult;

import java.util.List;

/**
 * Устойчивый парсер ответа от LLM и агрегатор замечаний (FT-07).
 * <p>
 * Извлекает JSON-объект из текстового ответа модели (даже если модель обернула его в Markdown-блок
 * {@code ```json ... ```} или добавила вводный/заключительный текст вокруг фигурных скобок)
 * и объединяет замечания от LLM с локальными замечаниями {@link DiffPreparer}.
 */
public class ReviewParser {

    /**
     * Создаёт экземпляр парсера ответов LLM {@link ReviewParser}.
     */
    public ReviewParser() {
    }

    /**
     * Парсит сырой текстовый ответ от LLM в доменную модель {@link ReviewResult}.
     *
     * @param rawLlmResponse строка ответа, полученная от {@link dev.pragent.port.LlmClient}
     * @return распарсенный {@link ReviewResult}
     * @throws IllegalArgumentException если ответ пуст или не содержит валидного JSON-объекта ревью
     */
    public ReviewResult parse(String rawLlmResponse) {
        throw new UnsupportedOperationException("TODO: Gate 4");
    }

    /**
     * Парсит ответ от LLM и объединяет его замечания с локальными замечаниями
     * (например, по забытым в {@code .gitignore} файлам или превышению размера PR),
     * при необходимости повышая итоговый {@link ReviewResult.Verdict}.
     *
     * @param rawLlmResponse строка ответа от LLM
     * @param localFindings  список локальных замечаний от {@link DiffPreparer}
     * @return объединённый {@link ReviewResult}
     */
    public ReviewResult parseAndMerge(String rawLlmResponse, List<ReviewResult.Finding> localFindings) {
        throw new UnsupportedOperationException("TODO: Gate 4");
    }

    /**
     * Формирует {@link ReviewResult} исключительно из локальных замечаний в ситуации,
     * когда после фильтрации не осталось файлов для отправки в LLM, но были обнаружены
     * мусорные артефакты (забытые в {@code .gitignore}).
     *
     * @param localFindings непустой список локальных замечаний
     * @return сформированный {@link ReviewResult} без вызова внешней LLM
     */
    public ReviewResult fromLocalFindingsOnly(List<ReviewResult.Finding> localFindings) {
        throw new UnsupportedOperationException("TODO: Gate 4");
    }
}
