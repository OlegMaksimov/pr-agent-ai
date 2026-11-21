package dev.pragent.domain;

import java.nio.file.Path;
import java.util.Map;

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

    /** Базовый адрес OpenAI-совместимого Chat Completions API по умолчанию. */
    public static final String DEFAULT_LLM_API_URL = "https://api.openai.com/v1/chat/completions";

    /** Модель LLM по умолчанию (оптимальная по стоимости и скорости для потокового ревью PR). */
    public static final String DEFAULT_LLM_MODEL = "claude-haiku-5-5";

    /** Альтернативный пресет модели LLM (Gemini 4 Argon). */
    public static final String MODEL_GEMINI_4_ARGON = "gemini-4-argon";

    /**
     * Загружает и валидирует конфигурацию из иерархии источников:
     * дефолты -> файл конфигурации (ConfigMap) -> файл секретов (Vault) -> переменные окружения -> аргументы CLI.
     *
     * @param args аргументы командной строки
     * @param env  карта переменных окружения
     * @return валидированный экземпляр {@link Config}
     */
    public static Config load(String[] args, Map<String, String> env) {
        throw new UnsupportedOperationException("TODO: Gate 4");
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
