package dev.pragent.adapter.github;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.port.GitHubApi;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.stream.StreamSupport;

/**
 * Инфраструктурный HTTP-адаптер порта {@link GitHubApi} на базе стандартного {@link HttpClient} JDK 24.
 * <p>
 * Работает с GitHub REST API v3 ({@code Accept: application/vnd.github+json}) и соблюдает таймауты из NFT-04.
 */
public class HttpGitHubApi implements GitHubApi {

    /** Таймаут установления TCP/TLS-соединения по умолчанию (NFT-04). */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** Таймаут ожидания HTTP-ответа от GitHub REST API по умолчанию (NFT-04). */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String baseUrl;
    private final String token;

    /**
     * Создаёт HTTP-клиент к GitHub REST API со стандартным {@link HttpClient}.
     *
     * @param baseUrl базовый URL GitHub API (например, {@code https://api.github.com})
     * @param token   токен авторизации GitHub ({@code GITHUB_TOKEN}; может быть пустым для публичных репозиториев в {@code --dry-run})
     */
    public HttpGitHubApi(String baseUrl, String token) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(CONNECT_TIMEOUT)
                        .followRedirects(HttpClient.Redirect.NORMAL)
                        .build(),
                baseUrl,
                token
        );
    }

    /**
     * Создаёт HTTP-клиент к GitHub REST API с внешне сконфигурированным {@link HttpClient}.
     *
     * @param httpClient экземпляр {@link HttpClient}
     * @param baseUrl    базовый URL GitHub API
     * @param token      токен авторизации GitHub
     */
    public HttpGitHubApi(HttpClient httpClient, String baseUrl, String token) {
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
        this.baseUrl = trimTrailingSlash(baseUrl);
        this.token = token != null ? token.trim() : "";
    }

    @Override
    public PullRequestInfo getPullRequest(String repo, int prNumber) {
        String url = baseUrl + "/repos/" + repo + "/pulls/" + prNumber;
        JsonNode root = sendJsonRequest("GET", url, null);

        return new PullRequestInfo(
                root.path("number").asInt(prNumber),
                root.path("title").asText(""),
                root.path("body").isNull() ? "" : root.path("body").asText(""),
                root.path("user").path("login").asText("unknown"),
                root.path("draft").asBoolean(false),
                root.path("base").path("ref").asText("main"),
                root.path("head").path("ref").asText("head"),
                root.path("head").path("sha").asText("")
        );
    }

    @Override
    public List<PullRequestFile> getPullRequestFiles(String repo, int prNumber) {
        String url = baseUrl + "/repos/" + repo + "/pulls/" + prNumber + "/files?per_page=100";
        JsonNode root = sendJsonRequest("GET", url, null);

        if (!root.isArray()) {
            return List.of();
        }
        return StreamSupport.stream(root.spliterator(), false)
                .map(HttpGitHubApi::parsePullRequestFile)
                .toList();
    }

    @Override
    public List<IssueComment> listIssueComments(String repo, int prNumber) {
        String url = baseUrl + "/repos/" + repo + "/issues/" + prNumber + "/comments?per_page=100";
        JsonNode root = sendJsonRequest("GET", url, null);

        if (!root.isArray()) {
            return List.of();
        }
        return StreamSupport.stream(root.spliterator(), false)
                .map(HttpGitHubApi::parseIssueComment)
                .toList();
    }

    @Override
    public IssueComment createIssueComment(String repo, int prNumber, String body) {
        String url = baseUrl + "/repos/" + repo + "/issues/" + prNumber + "/comments";
        JsonNode root = sendJsonRequest("POST", url, buildBodyPayload(body));
        return parseIssueComment(root);
    }

    @Override
    public IssueComment updateIssueComment(String repo, long commentId, String body) {
        String url = baseUrl + "/repos/" + repo + "/issues/comments/" + commentId;
        JsonNode root = sendJsonRequest("PATCH", url, buildBodyPayload(body));
        return parseIssueComment(root);
    }

    /**
     * Формирует JSON-тело запроса {@code {"body": "..."}} для создания или обновления комментария в GitHub.
     *
     * @param markdownBody текст комментария
     * @return сериализованная JSON-строка
     */
    private String buildBodyPayload(String markdownBody) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("body", markdownBody);
        return payload.toString();
    }

    /**
     * Преобразует JSON-узел файла из GitHub API в доменную запись {@link PullRequestFile}.
     *
     * @param item JSON-узел файла
     * @return объект {@link PullRequestFile}
     */
    private static PullRequestFile parsePullRequestFile(JsonNode item) {
        String patch = item.hasNonNull("patch") ? item.get("patch").asText() : null;
        return new PullRequestFile(
                item.path("filename").asText(""),
                item.path("status").asText("modified"),
                item.path("additions").asInt(0),
                item.path("deletions").asInt(0),
                patch
        );
    }

    /**
     * Преобразует JSON-узел комментария GitHub в доменную запись {@link IssueComment}.
     *
     * @param node JSON-узел комментария
     * @return объект {@link IssueComment}
     */
    private static IssueComment parseIssueComment(JsonNode node) {
        return new IssueComment(
                node.path("id").asLong(0L),
                node.path("body").asText(""),
                node.path("user").path("login").asText("unknown")
        );
    }

    /**
     * Выполняет HTTP-запрос к GitHub REST API, проверяет статус-код (2xx) и десериализует JSON-ответ.
     *
     * @param method      HTTP-метод ({@code GET}, {@code POST}, {@code PATCH})
     * @param url         полный URL ресурса GitHub API
     * @param jsonPayload JSON-тело запроса (может быть {@code null} для {@code GET})
     * @return корневой {@link JsonNode} ответа
     */
    private JsonNode sendJsonRequest(String method, String url, String jsonPayload) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "pr-review-ai-agent/1.0")
                    .header("X-GitHub-Api-Version", "2022-11-28");

            if (!token.isEmpty()) {
                builder.header("Authorization", "Bearer " + token);
            }

            if (jsonPayload != null) {
                builder.header("Content-Type", "application/json; charset=UTF-8");
                builder.method(method, HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException(
                        "GitHub API вернул HTTP " + response.statusCode() + " для " + method + " " + url + ": " + response.body()
                );
            }
            return objectMapper.readTree(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Запрос к GitHub API был прерван: " + url, e);
        } catch (IOException e) {
            throw new IllegalStateException("Ошибка ввода-вывода при обращении к GitHub API: " + url, e);
        }
    }

    /**
     * Удаляет завершающий слэш из базового URL.
     *
     * @param url исходный URL
     * @return нормализованный URL без завершающего {@code '/'}
     */
    private static String trimTrailingSlash(String url) {
        if (url == null || url.isBlank()) {
            return "";
        }
        String trimmed = url.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }
}
