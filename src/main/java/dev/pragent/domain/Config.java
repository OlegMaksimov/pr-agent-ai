package dev.pragent.domain;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;

/**
 * Иммутабельная конфигурация запуска PR Review AI-агента (FT-01, FT-05, NFT-01).
 * <p>
 * Поддерживает многоуровневую иерархию загрузки настроек (по возрастанию приоритета):
 * <ol>
 *     <li>Дефолтные константы ({@link #DEFAULT_MAX_FILES}, {@link #DEFAULT_MAX_PATCH_CHARS_PER_FILE} и др.).</li>
 *     <li>Файл конфигурации / смонтированный K8s ConfigMap ({@code --config} или {@code PR_AGENT_CONFIG_FILE}).</li>
 *     <li>Файл секретов из Vault / Secret Store ({@code --secrets-file} или {@code PR_AGENT_SECRETS_FILE}).</li>
 *     <li>Переменные окружения ({@code GITHUB_TOKEN}, {@code LLM_API_KEY}, {@code GITHUB_REPOSITORY} и др.) и аргументы CLI.</li>
 * </ol>
 *
 * @param repo                 полное имя репозитория на GitHub в формате {@code owner/name}
 * @param prNumber             номер проверяемого Pull Request (положительное число)
 * @param githubApiUrl         базовый URL GitHub REST API (по умолчанию {@link #DEFAULT_GITHUB_API_URL})
 * @param githubToken          токен доступа к GitHub API (маскируется при логировании и в {@link #toString()})
 * @param llmApiUrl            URL OpenAI-совместимого эндпоинта LLM ({@code /v1/chat/completions})
 * @param llmApiKey            API-ключ для доступа к LLM (маскируется при логировании и в {@link #toString()})
 * @param llmModel             идентификатор модели LLM (по умолчанию {@code claude-haiku-5-5}, также поддерживаются {@code gemini-4-argon} и др.)
 * @param maxFiles             максимальное количество файлов, отправляемых в LLM за одно ревью (по умолчанию 20)
 * @param maxPatchCharsPerFile максимальная длина патча одного файла в символах до обрезки (по умолчанию 4000)
 * @param maxTotalDiffChars    максимальный суммарный объём всех патчей в символах (по умолчанию 30000)
 * @param dryRun               флаг тестового режима ({@code --dry-run}): без публикации комментария в GitHub
 * @param failOnError          строгий режим: если {@code false} (по умолчанию), действует принцип Fail-Open (NFT-03)
 * @param configFile           путь к внешнему файлу конфигурации / ConfigMap (может быть {@code null})
 * @param secretsFile          путь к внешнему файлу секретов из Vault (может быть {@code null})
 * @param outputFile           путь для сохранения сгенерированного Markdown-отчёта на диск (может быть {@code null})
 */
public record Config(
        String repo,
        int prNumber,
        String githubApiUrl,
        String githubToken,
        String llmApiUrl,
        String llmApiKey,
        String llmModel,
        int maxFiles,
        int maxPatchCharsPerFile,
        int maxTotalDiffChars,
        boolean dryRun,
        boolean failOnError,
        Path configFile,
        Path secretsFile,
        Path outputFile
) {
    /** Рекомендуемый лимит количества файлов в коротком атомарном PR (FT-05). */
    public static final int DEFAULT_MAX_FILES = 20;

    /** Лимит символов unified diff патча на один файл по умолчанию (FT-05). */
    public static final int DEFAULT_MAX_PATCH_CHARS_PER_FILE = 4_000;

    /** Лимит суммарного количества символов диффа всех файлов по умолчанию (FT-05). */
    public static final int DEFAULT_MAX_TOTAL_DIFF_CHARS = 30_000;

    /** Базовый адрес GitHub REST API по умолчанию. */
    public static final String DEFAULT_GITHUB_API_URL = "https://api.github.com";

    /** Базовый адрес OpenAI-совместимого Chat Completions API по умолчанию (тариф OpenCode Go). */
    public static final String DEFAULT_LLM_API_URL = "https://opencode.ai/zen/go/v1/chat/completions";

    /** Модель LLM по умолчанию в тарифе OpenCode Go (оптимальная по стоимости: $0.10/1M in, $0.50/1M out). */
    public static final String DEFAULT_LLM_MODEL = "claude-haiku-5-5";

    /** Альтернативный пресет модели LLM (Gemini 4 Argon). */
    public static final String MODEL_GEMINI_4_ARGON = "gemini-4-argon";

    /** Набор булевых CLI-флагов, не требующих последующего аргумента-значения. */
    private static final Set<String> BOOLEAN_CLI_FLAGS = Set.of("dry-run", "fail-on-error");

    /**
     * Загружает и валидирует конфигурацию из иерархии источников:
     * дефолты -> файл конфигурации (ConfigMap) -> файл секретов (Vault) -> переменные окружения -> аргументы CLI.
     *
     * @param args аргументы командной строки
     * @param env  карта переменных окружения
     * @return валидированный экземпляр {@link Config}
     * @throws IllegalArgumentException если отсутствуют обязательные параметры или значения некорректны
     */
    public static Config load(String[] args, Map<String, String> env) {
        Map<String, String> safeEnv = Optional.ofNullable(env).orElseGet(Map::of);
        Map<String, String> cliMap = parseCliArgs(args);

        Path configFilePath = resolvePath(cliMap.get("config"), safeEnv.get("PR_AGENT_CONFIG_FILE"));
        Path secretsFilePath = resolvePath(cliMap.get("secrets-file"), safeEnv.get("PR_AGENT_SECRETS_FILE"));
        Path outputFilePath = resolvePath(cliMap.get("output"), safeEnv.get("PR_AGENT_OUTPUT_FILE"));

        Properties configProps = loadPropertiesFile(configFilePath);
        Properties secretProps = loadPropertiesFile(secretsFilePath);

        String repo = firstNonBlank(
                cliMap.get("repo"),
                safeEnv.get("GITHUB_REPOSITORY"),
                safeEnv.get("PR_REPO"),
                secretProps.getProperty("repo"),
                configProps.getProperty("repo")
        );

        String prRaw = firstNonBlank(
                cliMap.get("pr"),
                safeEnv.get("PR_NUMBER"),
                safeEnv.get("GITHUB_PR_NUMBER"),
                secretProps.getProperty("pr.number"),
                configProps.getProperty("pr.number")
        );

        int prNumber = parsePositiveInt("prNumber", prRaw);
        if (repo == null || repo.isBlank() || !repo.contains("/")) {
            throw new IllegalArgumentException("Параметр 'repo' обязателен и должен иметь формат 'owner/name'");
        }

        String githubApiUrl = firstNonBlank(
                cliMap.get("github-api-url"),
                safeEnv.get("GITHUB_API_URL"),
                configProps.getProperty("github.api.url"),
                DEFAULT_GITHUB_API_URL
        );

        String githubToken = firstNonBlank(
                cliMap.get("github-token"),
                safeEnv.get("GITHUB_TOKEN"),
                secretProps.getProperty("github.token"),
                configProps.getProperty("github.token"),
                ""
        );

        String llmApiUrl = firstNonBlank(
                cliMap.get("llm-api-url"),
                safeEnv.get("LLM_API_URL"),
                configProps.getProperty("llm.api.url"),
                DEFAULT_LLM_API_URL
        );

        String llmApiKey = firstNonBlank(
                cliMap.get("llm-api-key"),
                safeEnv.get("LLM_API_KEY"),
                secretProps.getProperty("llm.api.key"),
                configProps.getProperty("llm.api.key"),
                ""
        );

        String llmModel = firstNonBlank(
                cliMap.get("llm-model"),
                safeEnv.get("LLM_MODEL"),
                configProps.getProperty("llm.model"),
                DEFAULT_LLM_MODEL
        );

        int maxFiles = parsePositiveIntOrDefault(
                firstNonBlank(cliMap.get("max-files"), safeEnv.get("MAX_FILES"), configProps.getProperty("max.files")),
                DEFAULT_MAX_FILES
        );

        int maxPatchChars = parsePositiveIntOrDefault(
                firstNonBlank(
                        cliMap.get("max-patch-chars"),
                        safeEnv.get("MAX_PATCH_CHARS_PER_FILE"),
                        configProps.getProperty("max.patch.chars.per.file")
                ),
                DEFAULT_MAX_PATCH_CHARS_PER_FILE
        );

        int maxTotalChars = parsePositiveIntOrDefault(
                firstNonBlank(
                        cliMap.get("max-total-chars"),
                        safeEnv.get("MAX_TOTAL_DIFF_CHARS"),
                        configProps.getProperty("max.total.diff.chars")
                ),
                DEFAULT_MAX_TOTAL_DIFF_CHARS
        );

        boolean dryRun = parseBoolean(
                firstNonBlank(cliMap.get("dry-run"), safeEnv.get("DRY_RUN"), configProps.getProperty("dry.run"))
        );

        boolean failOnError = parseBoolean(
                firstNonBlank(cliMap.get("fail-on-error"), safeEnv.get("FAIL_ON_ERROR"), configProps.getProperty("fail.on.error"))
        );

        return new Config(
                repo.trim(),
                prNumber,
                githubApiUrl.trim(),
                githubToken,
                llmApiUrl.trim(),
                llmApiKey,
                llmModel.trim(),
                maxFiles,
                maxPatchChars,
                maxTotalChars,
                dryRun,
                failOnError,
                configFilePath,
                secretsFilePath,
                outputFilePath
        );
    }

    /**
     * Разбирает массив аргументов командной строки вида {@code --key value} и булевых флагов ({@code --dry-run}, {@code --fail-on-error}).
     *
     * @param args массив аргументов CLI
     * @return карта распознанных ключей и значений
     */
    private static Map<String, String> parseCliArgs(String[] args) {
        Map<String, String> result = new HashMap<>();
        if (args == null) {
            return result;
        }
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg == null || !arg.startsWith("--")) {
                continue;
            }
            String key = arg.substring(2);
            if (BOOLEAN_CLI_FLAGS.contains(key)) {
                result.put(key, "true");
            } else if (i + 1 < args.length && args[i + 1] != null && !args[i + 1].startsWith("--")) {
                result.put(key, args[++i]);
            }
        }
        return result;
    }

    /**
     * Определяет файловый путь из аргумента CLI или переменной окружения.
     *
     * @param cliValue значение пути из CLI
     * @param envValue значение пути из переменной окружения
     * @return объект {@link Path} или {@code null}, если путь не задан
     */
    private static Path resolvePath(String cliValue, String envValue) {
        return Optional.ofNullable(firstNonBlank(cliValue, envValue))
                .map(Path::of)
                .orElse(null);
    }

    /**
     * Загружает {@link Properties} из внешнего файла конфигурации (ConfigMap) или файла секретов (Vault).
     *
     * @param path путь к {@code .properties}-файлу (может быть {@code null})
     * @return загруженные свойства (пустые, если {@code path == null})
     * @throws IllegalArgumentException если указанный файл не существует или недоступен для чтения
     */
    private static Properties loadPropertiesFile(Path path) {
        Properties props = new Properties();
        if (path == null) {
            return props;
        }
        if (!Files.exists(path)) {
            throw new IllegalArgumentException("Файл конфигурации/секретов не найден: " + path);
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            props.load(reader);
            return props;
        } catch (IOException e) {
            throw new IllegalArgumentException("Не удалось прочитать файл: " + path, e);
        }
    }

    /**
     * Возвращает первое непустое (не {@code null} и не blank) строковое значение из переданного списка по приоритету через Stream API.
     *
     * @param values значения в порядке убывания приоритета
     * @return первое непустое значение или {@code null}
     */
    private static String firstNonBlank(String... values) {
        return Optional.ofNullable(values)
                .stream()
                .flatMap(Arrays::stream)
                .filter(Objects::nonNull)
                .filter(v -> !v.isBlank())
                .findFirst()
                .orElse(null);
    }

    /**
     * Парсит и проверяет обязательный положительный целочисленный параметр ({@code > 0}).
     *
     * @param fieldName имя поля для информативного сообщения об ошибке
     * @param rawValue  строковое представление числа
     * @return положительное целое число
     * @throws IllegalArgumentException если строка пуста, не является числом или {@code <= 0}
     */
    private static int parsePositiveInt(String fieldName, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) {
            throw new IllegalArgumentException("Обязательный числовой параметр '" + fieldName + "' не задан");
        }
        try {
            int parsed = Integer.parseInt(rawValue.trim());
            if (parsed <= 0) {
                throw new IllegalArgumentException("Параметр '" + fieldName + "' должен быть положительным числом: " + parsed);
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Параметр '" + fieldName + "' имеет неверный числовой формат: " + rawValue, e);
        }
    }

    /**
     * Парсит положительное целое число или возвращает значение по умолчанию, если строка не задана.
     *
     * @param rawValue     строковое значение параметра
     * @param defaultValue значение по умолчанию
     * @return распарсенное положительное число или {@code defaultValue}
     */
    private static int parsePositiveIntOrDefault(String rawValue, int defaultValue) {
        return Optional.ofNullable(rawValue)
                .filter(v -> !v.isBlank())
                .map(v -> parsePositiveInt("limit", v))
                .orElse(defaultValue);
    }

    /**
     * Парсит булев флаг из строки ({@code "true"} -> {@code true}, иначе {@code false}).
     *
     * @param rawValue строковое представление флага
     * @return булево значение
     */
    private static boolean parseBoolean(String rawValue) {
        return Optional.ofNullable(rawValue)
                .map(String::trim)
                .map(Boolean::parseBoolean)
                .orElse(false);
    }

    /**
     * Возвращает строковое представление конфигурации со скрытыми секретами ({@code [REDACTED]}) согласно NFT-01.
     *
     * @return безопасная для логирования строка конфигурации
     */
    @Override
    public String toString() {
        return "Config[repo=" + repo
                + ", prNumber=" + prNumber
                + ", githubApiUrl=" + githubApiUrl
                + ", githubToken=[REDACTED]"
                + ", llmApiUrl=" + llmApiUrl
                + ", llmApiKey=[REDACTED]"
                + ", llmModel=" + llmModel
                + ", maxFiles=" + maxFiles
                + ", maxPatchCharsPerFile=" + maxPatchCharsPerFile
                + ", maxTotalDiffChars=" + maxTotalDiffChars
                + ", dryRun=" + dryRun
                + ", failOnError=" + failOnError + "]";
    }
}
