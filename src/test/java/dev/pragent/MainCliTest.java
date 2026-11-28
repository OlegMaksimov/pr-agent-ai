package dev.pragent;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Интеграционный тест CLI-точки входа {@link Main} в режиме {@code --dry-run} с сохранением отчёта в файл.
 */
class MainCliTest {

    private static final String PR_JSON = """
            {
              "number": 10,
              "title": "Add OrderRepository",
              "body": "PR description",
              "draft": false,
              "user": { "login": "dev" },
              "base": { "ref": "main" },
              "head": { "ref": "feat/repo", "sha": "111" }
            }
            """;

    private static final String FILES_JSON = """
            [
              {
                "filename": "src/OrderRepository.java",
                "status": "added",
                "additions": 10,
                "deletions": 0,
                "patch": "@@ -0,0 +1,4 @@\\n+public void run(String q) { stmt.execute(q); }"
              }
            ]
            """;

    private HttpServer githubServer;

    @BeforeEach
    void setUp() throws IOException {
        githubServer = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        githubServer.createContext("/repos/roman/demo/pulls/10", exchange -> {
            String body = exchange.getRequestURI().getPath().endsWith("/files") ? FILES_JSON : PR_JSON;
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        githubServer.start();
    }

    @AfterEach
    void tearDown() {
        if (githubServer != null) {
            githubServer.stop(0);
        }
    }

    @Test
    @DisplayName("Main CLI: Сквозной запуск --dry-run со StubLlmClient и записью Markdown-отчёта в --output файл")
    void shouldExecuteDryRunAndWriteMarkdownOutputFile(@TempDir Path tempDir) throws IOException {
        Path outputFile = tempDir.resolve("review-report.md");
        String apiUrl = "http://127.0.0.1:" + githubServer.getAddress().getPort();
        String[] args = {
                "--repo", "roman/demo",
                "--pr", "10",
                "--github-api-url", apiUrl,
                "--dry-run",
                "--output", outputFile.toString()
        };

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int exitCode = Main.execute(
                args,
                Map.of(),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8)
        );

        assertThat(exitCode).isZero();
        assertThat(Files.exists(outputFile)).isTrue();
        assertThat(Files.readString(outputFile, StandardCharsets.UTF_8))
                .startsWith("<!-- ai-pr-review-agent -->")
                .contains("src/OrderRepository.java");
    }

    @Test
    @DisplayName("Main CLI: Возврат кода ошибки 1 при невалидных аргументах командной строки")
    void shouldReturnExitCodeOneOnInvalidCliArguments() {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

        int exitCode = Main.execute(
                new String[]{"--pr", "0"},
                Map.of(),
                new PrintStream(outBuf, true, StandardCharsets.UTF_8),
                new PrintStream(errBuf, true, StandardCharsets.UTF_8)
        );

        assertThat(exitCode).isEqualTo(1);
    }
}
