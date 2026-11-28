package dev.pragent.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.pragent.domain.ReviewResult;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Устойчивый парсер ответа от LLM и агрегатор замечаний (FT-07).
 * <p>
 * Извлекает JSON-объект из текстового ответа модели (даже если модель обернула его в Markdown-блок
 * {@code ```json ... ```} или добавила вводный/заключительный текст вокруг фигурных скобок)
 * и объединяет замечания от LLM с локальными замечаниями {@link DiffPreparer}.
 */
public class ReviewParser {

    private final ObjectMapper objectMapper = new ObjectMapper();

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
        String jsonText = extractJsonObject(rawLlmResponse);
        try {
            JsonNode root = objectMapper.readTree(jsonText);
            if (root == null || !root.isObject()) {
                throw new IllegalArgumentException("Ответ LLM не является JSON-объектом");
            }

            String summary = root.path("summary").asText("Ревью завершено.");
            ReviewResult.Verdict verdict = parseEnum(
                    ReviewResult.Verdict.class,
                    root.path("verdict").asText("COMMENT"),
                    ReviewResult.Verdict.COMMENT
            );

            List<ReviewResult.Finding> findings = new ArrayList<>();
            JsonNode findingsNode = root.path("findings");
            if (findingsNode.isArray()) {
                for (JsonNode item : findingsNode) {
                    findings.add(parseFinding(item));
                }
            }

            ReviewResult.Verdict effectiveVerdict = escalateVerdictIfNeeded(verdict, findings);
            return new ReviewResult(summary, effectiveVerdict, List.copyOf(findings));
        } catch (IOException e) {
            throw new IllegalArgumentException("Не удалось распарсить JSON из ответа LLM: " + e.getMessage(), e);
        }
    }

    /**
     * Парсит ответ от LLM и объединяет его замечания с локальными замечаниями через {@link Stream#concat}
     * (например, по забытым в {@code .gitignore} файлам или превышению размера PR),
     * при необходимости повышая итоговый {@link ReviewResult.Verdict}.
     *
     * @param rawLlmResponse строка ответа от LLM
     * @param localFindings  список локальных замечаний от {@link DiffPreparer}
     * @return объединённый {@link ReviewResult}
     */
    public ReviewResult parseAndMerge(String rawLlmResponse, List<ReviewResult.Finding> localFindings) {
        ReviewResult llmResult = parse(rawLlmResponse);
        List<ReviewResult.Finding> safeLocal = Optional.ofNullable(localFindings).orElseGet(List::of);
        if (safeLocal.isEmpty()) {
            return llmResult;
        }

        List<ReviewResult.Finding> mergedFindings = Stream.concat(
                safeLocal.stream(),
                llmResult.findings().stream()
        ).toList();

        ReviewResult.Verdict mergedVerdict = escalateVerdictIfNeeded(llmResult.verdict(), mergedFindings);
        return new ReviewResult(llmResult.summary(), mergedVerdict, mergedFindings);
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
        List<ReviewResult.Finding> safeFindings = Optional.ofNullable(localFindings).map(List::copyOf).orElseGet(List::of);
        ReviewResult.Verdict verdict = escalateVerdictIfNeeded(ReviewResult.Verdict.COMMENT, safeFindings);
        String summary = "Обнаружены замечания к структуре Pull Request и составу файлов (артефакты сборки / размер PR).";
        return new ReviewResult(summary, verdict, safeFindings);
    }

    /**
     * Преобразует один JSON-узел массива {@code findings} в доменную запись {@link ReviewResult.Finding}.
     *
     * @param node JSON-узел одного замечания
     * @return объект {@link ReviewResult.Finding}
     */
    private static ReviewResult.Finding parseFinding(JsonNode node) {
        ReviewResult.Severity severity = parseEnum(
                ReviewResult.Severity.class,
                node.path("severity").asText("MINOR"),
                ReviewResult.Severity.MINOR
        );
        ReviewResult.Category category = parseEnum(
                ReviewResult.Category.class,
                node.path("category").asText("MAINTAINABILITY"),
                ReviewResult.Category.MAINTAINABILITY
        );
        String file = node.path("file").asText("unknown");
        Integer line = node.hasNonNull("line") && node.get("line").isNumber() ? node.get("line").asInt() : null;
        String title = node.path("title").asText("Замечание к коду");
        String details = node.path("details").asText("");
        String suggestion = node.path("suggestion").asText("");

        return new ReviewResult.Finding(severity, category, file, line, title, details, suggestion);
    }

    /**
     * Повышает итоговый вердикт до {@link ReviewResult.Verdict#REQUEST_CHANGES}, если среди замечаний
     * присутствуют {@code CRITICAL} или {@code MAJOR}, либо до {@link ReviewResult.Verdict#COMMENT},
     * если есть некритичные замечания при исходном вердикте {@code APPROVE}.
     *
     * @param currentVerdict исходный вердикт от LLM
     * @param findings       полный список замечаний
     * @return скорректированный {@link ReviewResult.Verdict}
     */
    private static ReviewResult.Verdict escalateVerdictIfNeeded(
            ReviewResult.Verdict currentVerdict,
            List<ReviewResult.Finding> findings
    ) {
        boolean hasCriticalOrMajor = findings.stream().anyMatch(
                f -> f.severity() == ReviewResult.Severity.CRITICAL || f.severity() == ReviewResult.Severity.MAJOR
        );
        if (hasCriticalOrMajor) {
            return ReviewResult.Verdict.REQUEST_CHANGES;
        }
        if (!findings.isEmpty() && currentVerdict == ReviewResult.Verdict.APPROVE) {
            return ReviewResult.Verdict.COMMENT;
        }
        return currentVerdict;
    }

    /**
     * Извлекает подстроку JSON-объекта от первой открывающей {@code '{'} до последней закрывающей {@code '}'},
     * отбрасывая возможные Markdown-обёртки {@code ```json} и вводный текст от LLM.
     *
     * @param raw сырой текстовый ответ от LLM
     * @return извлечённая JSON-строка
     * @throws IllegalArgumentException если ответ пуст или не содержит пары фигурных скобок
     */
    private static String extractJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalArgumentException("Ответ от LLM пуст");
        }
        int firstBrace = raw.indexOf('{');
        int lastBrace = raw.lastIndexOf('}');
        if (firstBrace < 0 || lastBrace <= firstBrace) {
            throw new IllegalArgumentException("В ответе LLM не найден JSON-объект '{...}'");
        }
        return raw.substring(firstBrace, lastBrace + 1);
    }

    /**
     * Безопасно парсит значение {@link Enum} без учёта регистра с возвратом значения по умолчанию при неизвестной константе.
     *
     * @param enumClass класс перечисления
     * @param rawValue  строковое значение из JSON
     * @param fallback  значение по умолчанию
     * @param <E>       тип перечисления
     * @return распознанная константа перечисления или {@code fallback}
     */
    private static <E extends Enum<E>> E parseEnum(Class<E> enumClass, String rawValue, E fallback) {
        if (rawValue == null || rawValue.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(enumClass, rawValue.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }
}
