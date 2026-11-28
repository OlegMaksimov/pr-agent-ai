package dev.pragent;

import dev.pragent.adapter.github.HttpGitHubApi;
import dev.pragent.adapter.llm.OpenAiCompatibleLlmClient;
import dev.pragent.adapter.llm.StubLlmClient;
import dev.pragent.domain.Config;
import dev.pragent.domain.RunReport;
import dev.pragent.port.GitHubApi;
import dev.pragent.port.LlmClient;
import dev.pragent.service.CommentFormatter;
import dev.pragent.service.DiffPreparer;
import dev.pragent.service.PromptBuilder;
import dev.pragent.service.ReviewParser;
import dev.pragent.service.ReviewService;
import dev.pragent.service.SecretRedactor;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * Входной адаптер (Driving Adapter / CLI Entrypoint) приложения PR Review AI Agent.
 * <p>
 * Отвечает за загрузку {@link Config} (из ConfigMap/файла, Vault-секретов, переменных окружения и аргументов CLI),
 * инициализацию HTTP-адаптеров (или {@link StubLlmClient} для режима {@code --dry-run}),
 * запуск {@link ReviewService}, сохранение отчёта на диск (при {@code --output}) и возврат корректного кода завершения.
 */
public class Main {

    /**
     * Закрытый конструктор утилитного класса точки входа.
     */
    private Main() {
    }

    /**
     * Точка входа CLI-приложения.
     *
     * @param args аргументы командной строки (например, {@code --repo owner/name --pr 42 --dry-run})
     */
    public static void main(String[] args) {
        java.nio.charset.Charset consoleCharset = System.console() != null
                ? System.console().charset()
                : StandardCharsets.UTF_8;
        PrintStream consoleOut = new PrintStream(System.out, true, consoleCharset);
        PrintStream consoleErr = new PrintStream(System.err, true, consoleCharset);
        int exitCode = execute(args, System.getenv(), consoleOut, consoleErr);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    /**
     * Выполняет полный цикл запуска CLI с возможностью перехвата потоков вывода и кода возврата в тестах.
     *
     * @param args аргументы командной строки
     * @param env  переменные окружения
     * @param out  поток стандартного вывода
     * @param err  поток вывода ошибок
     * @return код завершения процесса ({@code 0} при успехе или в режиме Fail-Open, {@code 1} при ошибке в строгом режиме {@code failOnError} или неверных аргументах CLI)
     */
    public static int execute(String[] args, Map<String, String> env, PrintStream out, PrintStream err) {
        Config config;
        try {
            config = Config.load(args, env);
        } catch (IllegalArgumentException e) {
            err.println("[PR-Agent] Ошибка конфигурации: " + e.getMessage());
            return 1;
        }

        out.println("[PR-Agent] Запуск ревью с конфигурацией: " + config);

        GitHubApi gitHubApi = new HttpGitHubApi(config.githubApiUrl(), config.githubToken());
        LlmClient llmClient = selectLlmClient(config, out);

        SecretRedactor secretRedactor = new SecretRedactor();
        ReviewService reviewService = new ReviewService(
                gitHubApi,
                llmClient,
                new DiffPreparer(secretRedactor),
                secretRedactor,
                new PromptBuilder(),
                new ReviewParser(),
                new CommentFormatter()
        );

        RunReport report = reviewService.runReview(config);
        out.println("[PR-Agent] Статус завершения: " + report.status() + " (" + report.reason() + ")");

        if (report.formattedMarkdown() != null) {
            out.println("\n" + report.formattedMarkdown());
            writeOutputFileIfConfigured(config.outputFile(), report.formattedMarkdown(), out, err);
        }

        if (report.status() == RunReport.RunStatus.FAILED && config.failOnError()) {
            return 1;
        }
        return 0;
    }

    /**
     * Выбирает стратегию {@link LlmClient}: если задан {@code llmApiKey} — используется боевой
     * {@link OpenAiCompatibleLlmClient}; если ключ отсутствует в режиме {@code --dry-run} —
     * выбирается офлайн-стратегия {@link StubLlmClient}.
     *
     * @param config конфигурация запуска
     * @param out    поток вывода для информирования о выбранной стратегии
     * @return выбранная реализация {@link LlmClient}
     */
    private static LlmClient selectLlmClient(Config config, PrintStream out) {
        if (config.llmApiKey() == null || config.llmApiKey().isBlank()) {
            if (config.dryRun()) {
                out.println("[PR-Agent] LLM_API_KEY не задан в режиме --dry-run: используется офлайн-анализатор StubLlmClient");
                return new StubLlmClient();
            }
        }
        return new OpenAiCompatibleLlmClient(config.llmApiUrl(), config.llmApiKey(), config.llmModel());
    }

    /**
     * Сохраняет сформированный Markdown-отчёт в файл, если задан путь {@code --output} / {@code PR_AGENT_OUTPUT_FILE}.
     *
     * @param outputFile путь к целевому файлу
     * @param markdown   текст отчёта
     * @param out        поток стандартного вывода
     * @param err        поток ошибок
     */
    private static void writeOutputFileIfConfigured(Path outputFile, String markdown, PrintStream out, PrintStream err) {
        if (outputFile == null) {
            return;
        }
        try {
            Path parent = outputFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(outputFile, markdown, StandardCharsets.UTF_8);
            out.println("[PR-Agent] Markdown-отчёт сохранён в файл: " + outputFile);
        } catch (IOException e) {
            err.println("[PR-Agent] Не удалось сохранить отчёт в файл " + outputFile + ": " + e.getMessage());
        }
    }
}
