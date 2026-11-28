package dev.pragent.adapter.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.pragent.domain.Prompt;
import dev.pragent.port.LlmClient;

import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.StreamSupport;

/**
 * Детерминированная офлайн-реализация порта {@link LlmClient} (паттерн Strategy) для режима {@code --dry-run}
 * в случаях, когда внешний API-ключ LLM ({@code LLM_API_KEY}) не задан.
 * <p>
 * Выполняет быстрый эвристический анализ диффа из пользовательского промпта с использованием Stream API
 * (поиск потенциальных проблем безопасности, замаскированных секретов {@code [REDACTED]},
 * {@code System.out.println}, {@code TODO/FIXME}) и возвращает валидный JSON по контракту {@link dev.pragent.service.ReviewParser}.
 */
public class StubLlmClient implements LlmClient {

    private static final Pattern FILE_HEADER_PATTERN = Pattern.compile("### Файл: `([^`]+)`");

    /** Декларативный список эвристических правил для офлайн-анализа в режиме {@code --dry-run}. */
    private static final List<HeuristicRule> HEURISTIC_RULES = List.of(
            new HeuristicRule(
                    text -> text.contains("[REDACTED]"),
                    "CRITICAL",
                    "SECURITY",
                    "Обнаружен захардкоженный секрет в коде (замаскирован SecretRedactor)",
                    "В диффе присутствуют чувствительные данные, которые были перехвачены и заменены на [REDACTED].",
                    "Удалите секрет из исходного кода, выполните ротацию ключа и передавайте его через Vault / переменные окружения."
            ),
            new HeuristicRule(
                    text -> text.contains("stmt.execute(") || text.contains("createStatement()"),
                    "CRITICAL",
                    "SECURITY",
                    "Потенциальная SQL Injection при динамическом выполнении SQL",
                    "Использование сырого Statement без параметризации создаёт риск SQL-инъекции.",
                    "Используйте параметризованный PreparedStatement."
            ),
            new HeuristicRule(
                    text -> text.contains("System.out.print") || text.contains("printStackTrace()"),
                    "MINOR",
                    "MAINTAINABILITY",
                    "Использование консольного вывода вместо структурированного логгера",
                    "Прямой вывод в stdout/stderr затрудняет сбор и фильтрацию логов в продакшене.",
                    "Замените на структурированный логгер (SLF4J / System.Logger)."
            ),
            new HeuristicRule(
                    text -> text.contains("TODO") || text.contains("FIXME"),
                    "NIT",
                    "MAINTAINABILITY",
                    "Оставлен маркер незавершённой работы (TODO / FIXME)",
                    "В изменённом коде присутствуют пометки TODO/FIXME.",
                    "Завершите реализацию перед слиянием или привяжите номер задачи в трекере."
            )
    );

    private final ObjectMapper objectMapper = new ObjectMapper();

    /**
     * Создаёт экземпляр офлайн-анализатора {@link StubLlmClient}.
     */
    public StubLlmClient() {
    }

    @Override
    public String generateReview(Prompt prompt) {
        String userPrompt = Optional.ofNullable(prompt)
                .map(Prompt::userPrompt)
                .orElse("");

        ObjectNode root = objectMapper.createObjectNode();
        ArrayNode findings = root.putArray("findings");
        String currentFile = extractFirstFileName(userPrompt);

        HEURISTIC_RULES.stream()
                .filter(rule -> rule.matcher().test(userPrompt))
                .forEach(rule -> addFinding(findings, rule, currentFile));

        root.put(
                "summary",
                "Выполнен автоматический анализ изменений PR (режим StubLlmClient / Dry-Run). Проверены паттерны безопасности, чистоты кода и структуры диффа."
        );
        root.put("verdict", determineVerdict(findings));
        return root.toString();
    }

    /**
     * Извлекает имя первого проверяемого файла из секций пользовательского промпта.
     *
     * @param userPrompt текст пользовательского промпта
     * @return имя первого файла или {@code "PR_DIFF"}
     */
    private static String extractFirstFileName(String userPrompt) {
        Matcher matcher = FILE_HEADER_PATTERN.matcher(userPrompt);
        return matcher.find() ? matcher.group(1) : "PR_DIFF";
    }

    /**
     * Добавляет сработавшее эвристическое правило {@link HeuristicRule} в JSON-массив {@code findings}.
     *
     * @param findings целевой JSON-массив
     * @param rule     сработавшее эвристическое правило
     * @param file     имя файла
     */
    private static void addFinding(ArrayNode findings, HeuristicRule rule, String file) {
        ObjectNode node = findings.addObject();
        node.put("severity", rule.severity());
        node.put("category", rule.category());
        node.put("file", file);
        node.put("title", rule.title());
        node.put("details", rule.details());
        node.put("suggestion", rule.suggestion());
    }

    /**
     * Вычисляет вердикт на основе добавленных эвристических замечаний через Stream API.
     *
     * @param findings JSON-массив замечаний
     * @return строковый вердикт ({@code APPROVE}, {@code COMMENT} или {@code REQUEST_CHANGES})
     */
    private static String determineVerdict(ArrayNode findings) {
        if (findings.isEmpty()) {
            return "APPROVE";
        }
        boolean hasCriticalOrMajor = StreamSupport.stream(findings.spliterator(), false)
                .map(node -> node.path("severity").asText(""))
                .anyMatch(sev -> "CRITICAL".equals(sev) || "MAJOR".equals(sev));
        return hasCriticalOrMajor ? "REQUEST_CHANGES" : "COMMENT";
    }

    /**
     * Декларативное эвристическое правило для офлайн-анализа диффа.
     *
     * @param matcher    предикат срабатывания по тексту промпта
     * @param severity   критичность замечания
     * @param category   категория замечания
     * @param title      заголовок проблемы
     * @param details    подробное описание
     * @param suggestion рекомендация по исправлению
     */
    private record HeuristicRule(
            Predicate<String> matcher,
            String severity,
            String category,
            String title,
            String details,
            String suggestion
    ) {
    }
}
