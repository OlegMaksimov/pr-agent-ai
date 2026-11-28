package dev.pragent.adapter.github;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Интеграционные тесты HTTP-адаптера {@link HttpGitHubApi} на встроенном {@link HttpServer} JDK.
 */
class HttpGitHubApiTest {

    private static final String PR_JSON = """
            {
              "number": 42,
              "title": "Fix concurrency issue",
              "body": "Detailed PR body",
              "draft": false,
              "user": { "login": "contributor" },
              "base": { "ref": "main" },
              "head": { "ref": "fix/race", "sha": "abc999" }
            }
            """;

    private static final String FILES_JSON = """
            [
              {
                "filename": "src/Service.java",
                "status": "modified",
                "additions": 5,
                "deletions": 2,
                "patch": "@@ -1,2 +1,5 @@\\n+int x = 1;"
              }
            ]
            """;

    private static final String COMMENTS_JSON = """
            [
              {
                "id": 501,
                "body": "<!-- ai-pr-review-agent -->\\nOld comment",
                "user": { "login": "github-actions[bot]" }
              }
            ]
            """;

    private static final String CREATED_COMMENT_JSON = """
            {
              "id": 900,
              "body": "Created body",
              "user": { "login": "github-actions[bot]" }
            }
            """;

    private HttpServer server;
    private HttpGitHubApi gitHubApi;
    private final AtomicReference<String> lastAuthHeader = new AtomicReference<>();

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        registerRoutes();
        server.start();
        String baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
        gitHubApi = new HttpGitHubApi(baseUrl, "ghp_test_token_123");
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    @DisplayName("HttpGitHubApi: Чтение метаданных PR и списка изменённых файлов с передачей заголовка Authorization")
    void shouldFetchPullRequestInfoAndFiles() {
        PullRequestInfo pr = gitHubApi.getPullRequest("roman/app", 42);
        List<PullRequestFile> files = gitHubApi.getPullRequestFiles("roman/app", 42);

        assertThat(pr.number()).isEqualTo(42);
        assertThat(pr.title()).isEqualTo("Fix concurrency issue");
        assertThat(pr.author()).isEqualTo("contributor");
        assertThat(files).singleElement().extracting(PullRequestFile::filename).isEqualTo("src/Service.java");
        assertThat(lastAuthHeader.get()).isEqualTo("Bearer ghp_test_token_123");
    }

    @Test
    @DisplayName("HttpGitHubApi: Чтение, создание (POST) и обновление (PATCH) комментариев PR")
    void shouldListCreateAndUpdateIssueComments() {
        List<IssueComment> existing = gitHubApi.listIssueComments("roman/app", 42);
        IssueComment created = gitHubApi.createIssueComment("roman/app", 42, "New review");
        IssueComment updated = gitHubApi.updateIssueComment("roman/app", 501L, "Updated review");

        assertThat(existing).singleElement().extracting(IssueComment::id).isEqualTo(501L);
        assertThat(created.id()).isEqualTo(900L);
        assertThat(updated.id()).isEqualTo(900L);
    }

    @Test
    @DisplayName("HttpGitHubApi: Выбрасывание исключения при ответе GitHub со статусом 404/500")
    void shouldThrowExceptionOnNon2xxResponse() {
        assertThatThrownBy(() -> gitHubApi.getPullRequest("roman/unknown", 999))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("HTTP 404");
    }

    private void registerRoutes() {
        server.createContext("/repos/roman/app/pulls/42", exchange -> {
            lastAuthHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if (exchange.getRequestURI().getPath().endsWith("/files")) {
                respondJson(exchange, 200, FILES_JSON);
            } else {
                respondJson(exchange, 200, PR_JSON);
            }
        });
        server.createContext("/repos/roman/app/issues/42/comments", exchange -> {
            if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                respondJson(exchange, 201, CREATED_COMMENT_JSON);
            } else {
                respondJson(exchange, 200, COMMENTS_JSON);
            }
        });
        server.createContext("/repos/roman/app/issues/comments/501", exchange ->
                respondJson(exchange, 200, CREATED_COMMENT_JSON)
        );
        server.createContext("/repos/roman/unknown/pulls/999", exchange ->
                respondJson(exchange, 404, "{\"message\":\"Not Found\"}")
        );
    }

    private static void respondJson(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = exchange.getResponseBody()) {
            os.write(bytes);
        }
    }
}
