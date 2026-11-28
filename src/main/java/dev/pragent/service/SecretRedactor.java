package dev.pragent.service;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Сервис маскирования чувствительных данных (секретов) перед отправкой текста во внешнюю LLM (NFT-01).
 * <p>
 * Реализует принцип Open/Closed: правила маскирования задаются декларативным списком {@link RedactionRule}
 * (приватные PEM-ключи, токены GitHub/OpenAI/AWS, заголовки {@code Bearer}, присваивания {@code password/secret/api_key/token}).
 */
public class SecretRedactor {

    /** Маркер замены секретов по умолчанию. */
    public static final String REDACTED_MARKER = "[REDACTED]";

    private static final List<RedactionRule> DEFAULT_RULES = List.of(
            new RedactionRule(
                    "PEM_PRIVATE_KEY",
                    Pattern.compile("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z0-9 ]*PRIVATE KEY-----"),
                    REDACTED_MARKER
            ),
            new RedactionRule(
                    "GITHUB_CLASSIC_TOKEN",
                    Pattern.compile("\\bgh[pousr]_[A-Za-z0-9_]{20,}\\b"),
                    REDACTED_MARKER
            ),
            new RedactionRule(
                    "GITHUB_FINE_GRAINED_PAT",
                    Pattern.compile("\\bgithub_pat_[A-Za-z0-9_]{20,}\\b"),
                    REDACTED_MARKER
            ),
            new RedactionRule(
                    "OPENAI_API_KEY",
                    Pattern.compile("\\bsk-[A-Za-z0-9_-]{16,}\\b"),
                    REDACTED_MARKER
            ),
            new RedactionRule(
                    "AWS_ACCESS_KEY_ID",
                    Pattern.compile("\\bAKIA[0-9A-Z]{16}\\b"),
                    REDACTED_MARKER
            ),
            new RedactionRule(
                    "BEARER_AUTH_HEADER",
                    Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]{10,}"),
                    "Bearer " + REDACTED_MARKER
            ),
            new RedactionRule(
                    "SECRET_ASSIGNMENT",
                    Pattern.compile("(?i)\\b(password|passwd|secret|api_key|apikey|access_token|auth_token|private_key|vault_token)(\\s*[:=]\\s*)([\"'])([^\"'\\r\\n]{4,})\\3"),
                    "$1$2$3" + REDACTED_MARKER + "$3"
            )
    );

    private final List<RedactionRule> rules;

    /**
     * Создаёт экземпляр {@link SecretRedactor} с набором правил маскирования по умолчанию.
     */
    public SecretRedactor() {
        this(DEFAULT_RULES);
    }

    /**
     * Создаёт экземпляр {@link SecretRedactor} с пользовательским набором правил маскирования (Open/Closed Principle, NFT-06).
     *
     * @param customRules список декларативных правил маскирования
     */
    public SecretRedactor(List<RedactionRule> customRules) {
        this.rules = customRules != null ? List.copyOf(customRules) : DEFAULT_RULES;
    }

    /**
     * Декларативное правило поиска и маскирования одного типа секрета.
     *
     * @param name        понятное название правила (например, {@code PEM_PRIVATE_KEY}, {@code GITHUB_TOKEN})
     * @param pattern     скомпилированное регулярное выражение для обнаружения секрета
     * @param replacement строка подстановки с маркером {@code [REDACTED]}
     */
    public record RedactionRule(String name, Pattern pattern, String replacement) {
    }

    /**
     * Результат маскирования текста с подсчётом количества срабатываний правил.
     *
     * @param sanitizedText очищенный текст, безопасный для отправки во внешнюю LLM
     * @param redactedCount количество замаскированных секретов в тексте
     */
    public record RedactionResult(String sanitizedText, int redactedCount) {
    }

    /**
     * Выполняет маскирование всех известных типов секретов во входном тексте через функциональную свёртку Stream API
     * и возвращает как очищенный текст, так и количество замен.
     *
     * @param input исходный текст (unified diff патч файла или описание Pull Request)
     * @return результат {@link RedactionResult} с замаскированным текстом и числом найденных секретов
     */
    public RedactionResult redact(String input) {
        if (input == null || input.isEmpty()) {
            return new RedactionResult("", 0);
        }
        return rules.stream().reduce(
                new RedactionResult(input, 0),
                SecretRedactor::applySingleRule,
                (r1, r2) -> new RedactionResult(r2.sanitizedText(), r1.redactedCount() + r2.redactedCount())
        );
    }

    /**
     * Удобный метод, возвращающий только очищенную строку с замаскированными секретами ({@code [REDACTED]}).
     *
     * @param input исходный текст
     * @return строка, в которой все секреты заменены на {@code [REDACTED]}
     */
    public String redactText(String input) {
        return redact(input).sanitizedText();
    }

    /**
     * Применяет одно декларативное правило маскирования {@link RedactionRule} к текущему промежуточному результату.
     *
     * @param current текущий результат маскирования
     * @param rule    правило регулярного выражения
     * @return обновлённый {@link RedactionResult} с накопленным счётчиком замен
     */
    private static RedactionResult applySingleRule(RedactionResult current, RedactionRule rule) {
        Matcher matcher = rule.pattern().matcher(current.sanitizedText());
        int matchesCount = (int) matcher.results().count();
        if (matchesCount == 0) {
            return current;
        }
        String replaced = rule.pattern().matcher(current.sanitizedText()).replaceAll(rule.replacement());
        return new RedactionResult(replaced, current.redactedCount() + matchesCount);
    }
}
