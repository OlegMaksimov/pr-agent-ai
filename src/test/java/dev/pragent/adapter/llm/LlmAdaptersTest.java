package dev.pragent.adapter.llm;

import com.sun.net.httpserver.HttpServer;
import dev.pragent.domain.Prompt;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Тесты адаптеров {@link OpenAiCompatibleLlmClient} (включая Retry на 429/503, NFT-03) и {@link StubLlmClient}.
 */
class LlmAdaptersTest {

    private static final String OPENAI_SUCCESS_RESPONSE = """
            {
              "choices": [
                {
                  "message": {
                    "role": "assistant",
                    "content": "{\\"summary\\":\\"OK\\",\\"verdict\\":\\"APPROVE\\",\\"findings\\":[]}"
                  }
                }
              ]
            }
            """;

    private HttpServer server;
    private final AtomicInteger attemptCounter = new AtomicInteger(0);

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("OpenAiCompatibleLlmClient [NFT-03]: Успешный повтор (Retry) после временных ошибок HTTP 429 и 503")
    void shouldRetryOn429And503AndSucceedOnThirdAttempt() {
        server.createContext("/v1/chat/completions", exchange -> {
            int attempt = attemptCounter.incrementAndGet();
            int status = (attempt == 1) ? 429 : (attempt == 2 ? 503 : 200);
            String body = (status == 200) ? OPENAI_SUCCESS_RESPONSE : "{\"error\":\"rate limit or overloaded\"}";
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions";
        OpenAiCompatibleLlmClient client = new OpenAiCompatibleLlmClient(
                HttpClient.newHttpClient(), url, "sk-key", "claude-haiku-5-5", 2, 10L
        );

        String content = client.generateReview(new Prompt("System", "User"));

        assertThat(attemptCounter.get()).isEqualTo(3);
        assertThat(content).contains("\"verdict\":\"APPROVE\"");
    }

    @Test
    @DisplayName("OpenAiCompatibleLlmClient [NFT-03]: Исчерпание лимита попыток при постоянной ошибке HTTP 503")
    void shouldFailAfterMaxRetriesExhausted() {
        server.createContext("/v1/fail", exchange -> {
            attemptCounter.incrementAndGet();
            byte[] bytes = "Service Unavailable".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(503, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });

        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/fail";
        OpenAiCompatibleLlmClient client = new OpenAiCompatibleLlmClient(
                HttpClient.newHttpClient(), url, "sk-key", "claude-haiku-5-5", 2, 5L
        );

        assertThatThrownBy(() -> client.generateReview(new Prompt("System", "User")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 503");
        assertThat(attemptCounter.get()).isEqualTo(3);
    }

    @Test
    @DisplayName("StubLlmClient: Офлайн-эвристика обнаруживает замаскированные секреты [REDACTED] и SQL Injection")
    void shouldGenerateDeterministicJsonFindingsInStubLlmClient() {
        StubLlmClient stubClient = new StubLlmClient();
        Prompt prompt = new Prompt(
                "System",
                "### Файл: `src/PaymentDao.java`\n+String secret = \"[REDACTED]\";\n+stmt.execute(sql);"
        );

        String json = stubClient.generateReview(prompt);

        assertThat(json)
                .contains("\"verdict\":\"REQUEST_CHANGES\"")
                .contains("src/PaymentDao.java")
                .contains("SECURITY");
    }
}
