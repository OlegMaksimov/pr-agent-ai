package dev.pragent.adapter.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.pragent.domain.Prompt;
import dev.pragent.port.LlmClient;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Set;
import java.util.UUID;

/**
 * Инфраструктурный HTTP-адаптер порта {@link LlmClient} для любого OpenAI-совместимого API
 * ({@code POST /v1/chat/completions}: Claude Haiku / Gemini 4 Argon через AI Gateway / OpenRouter / LiteLLM / OpenAI).
 * <p>
 * Реализует политику автоматических повторов (Retry) при временных ошибках {@code HTTP 429, 500, 502, 503, 504} (NFT-03)
 * и соблюдает сетевые таймауты из NFT-04.
 */
public class OpenAiCompatibleLlmClient implements LlmClient {

    /** Таймаут установления соединения с шлюзом LLM (NFT-04). */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    /** Таймаут ожидания генерации ответа от LLM (NFT-04). */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(60);

    /** Максимальное количество повторных попыток при временных сбоях 429/5xx (NFT-03). */
    private static final int DEFAULT_MAX_RETRIES = 2;

    /** Начальная задержка перед повтором в миллисекундах по умолчанию. */
    private static final long DEFAULT_RETRY_BACKOFF_MILLIS = 300L;

    /** Коды HTTP-ответов, подлежащие автоматическому повтору (transient errors). */
    private static final Set<Integer> RETRYABLE_STATUS_CODES = Set.of(429, 500, 502, 503, 504);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiUrl;
    private final String apiKey;
    private final String model;
    private final int maxRetries;
    private final long retryBackoffMillis;
    private final String sessionId;

    /**
     * Создаёт клиент к OpenAI-совместимому API со стандартными настройками таймаутов и ретраев.
     *
     * @param apiUrl URL эндпоинта {@code /v1/chat/completions}
     * @param apiKey API-ключ авторизации
     * @param model  идентификатор модели (например, {@code claude-haiku-5-5} или {@code gemini-4-argon})
     */
    public OpenAiCompatibleLlmClient(String apiUrl, String apiKey, String model) {
        this(
                HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build(),
                apiUrl,
                apiKey,
                model,
                DEFAULT_MAX_RETRIES,
                DEFAULT_RETRY_BACKOFF_MILLIS
        );
    }

    /**
     * Создаёт клиент к OpenAI-совместимому API с настраиваемыми параметрами ретраев (удобно для тестирования).
     *
     * @param httpClient         экземпляр {@link HttpClient}
     * @param apiUrl             URL эндпоинта {@code /v1/chat/completions}
     * @param apiKey             API-ключ авторизации
     * @param model              идентификатор модели
     * @param maxRetries         количество повторных попыток при HTTP 429/5xx
     * @param retryBackoffMillis пауза между попытками в миллисекундах
     */
    public OpenAiCompatibleLlmClient(
            HttpClient httpClient,
            String apiUrl,
            String apiKey,
            String model,
            int maxRetries,
            long retryBackoffMillis
    ) {
        this.httpClient = httpClient;
        this.objectMapper = new ObjectMapper();
        this.apiUrl = apiUrl.trim();
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = model.trim();
        this.maxRetries = Math.max(0, maxRetries);
        this.retryBackoffMillis = Math.max(0L, retryBackoffMillis);
        String envSession = System.getenv("OPENCODE_SESSION_ID");
        this.sessionId = (envSession != null && !envSession.isBlank())
                ? envSession.trim()
                : "ses_" + UUID.randomUUID().toString().replace("-", "");
    }

    @Override
    public String generateReview(Prompt prompt) {
        String requestPayload = buildChatCompletionPayload(prompt);
        int attempt = 0;

        while (true) {
            attempt++;
            HttpResponse<String> response = executePost(requestPayload);
            int status = response.statusCode();

            if (status >= 200 && status < 300) {
                return extractMessageContent(response.body());
            }

            if (RETRYABLE_STATUS_CODES.contains(status) && attempt <= maxRetries) {
                sleepBeforeRetry(attempt);
                continue;
            }

            throw new IllegalStateException(
                    "LLM API вернул HTTP " + status + " после " + attempt + " попыток: " + response.body()
            );
        }
    }

    /**
     * Формирует JSON-запрос по спецификации OpenAI Chat Completions API.
     *
     * @param prompt системный и пользовательский промпты
     * @return сериализованный JSON-запрос
     */
    private String buildChatCompletionPayload(Prompt prompt) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", model);
        root.put("temperature", 0.1);

        ArrayNode messages = root.putArray("messages");
        ObjectNode systemMsg = messages.addObject();
        systemMsg.put("role", "system");
        systemMsg.put("content", prompt.systemPrompt());

        ObjectNode userMsg = messages.addObject();
        userMsg.put("role", "user");
        userMsg.put("content", prompt.userPrompt());

        return root.toString();
    }

    /**
     * Выполняет одиночный HTTP POST запрос к LLM API.
     *
     * @param jsonPayload JSON-тело запроса
     * @return HTTP-ответ {@link HttpResponse}
     */
    private HttpResponse<String> executePost(String jsonPayload) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(apiUrl))
                    .timeout(REQUEST_TIMEOUT)
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .header("Accept", "application/json")
                    .header("User-Agent", "opencode")
                    .header("x-opencode-session", sessionId)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonPayload, StandardCharsets.UTF_8));

            if (!apiKey.isEmpty()) {
                builder.header("Authorization", "Bearer " + apiKey);
            }

            return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Запрос к LLM API был прерван", e);
        } catch (IOException e) {
            throw new IllegalStateException("Ошибка сети при обращении к LLM API: " + e.getMessage(), e);
        }
    }

    /**
     * Извлекает текстовое содержимое ответа ассистента ({@code choices[0].message.content}) из JSON-ответа OpenAI API.
     *
     * @param responseBody сырое тело HTTP-ответа
     * @return содержимое поля {@code content}
     */
    private String extractMessageContent(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            JsonNode choices = root.path("choices");
            if (!choices.isArray() || choices.isEmpty()) {
                throw new IllegalStateException("Ответ LLM API не содержит массива 'choices'");
            }
            String content = choices.get(0).path("message").path("content").asText("");
            if (content.isBlank()) {
                throw new IllegalStateException("Поле 'choices[0].message.content' в ответе LLM пусто");
            }
            return content;
        } catch (IOException e) {
            throw new IllegalStateException("Некорректный JSON-ответ от LLM API: " + e.getMessage(), e);
        }
    }

    /**
     * Выполняет экспоненциальную паузу перед повторным запросом к LLM API.
     *
     * @param attempt номер текущей попытки (начиная с 1)
     */
    private void sleepBeforeRetry(int attempt) {
        if (retryBackoffMillis <= 0) {
            return;
        }
        try {
            Thread.sleep(retryBackoffMillis * attempt);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Ожидание перед повторным запросом к LLM было прервано", e);
        }
    }
}
