package dev.pragent.fake;

import dev.pragent.domain.Prompt;
import dev.pragent.port.LlmClient;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Потокобезопасная In-Memory Fake реализация порта {@link LlmClient} для быстрых детерминированных TDD-тестов.
 */
public class FakeLlmClient implements LlmClient {

    private static final String DEFAULT_RESPONSE = """
            {
              "summary": "Изменения выглядят корректно.",
              "verdict": "APPROVE",
              "findings": []
            }
            """;

    private final AtomicReference<String> cannedResponse = new AtomicReference<>(DEFAULT_RESPONSE);
    private final AtomicReference<Supplier<? extends RuntimeException>> failureSupplier = new AtomicReference<>();
    private final AtomicReference<Prompt> lastReceivedPrompt = new AtomicReference<>();
    private final AtomicInteger callCount = new AtomicInteger(0);

    public void setCannedResponse(String response) {
        this.cannedResponse.set(response);
    }

    public void setFailureSupplier(Supplier<? extends RuntimeException> supplier) {
        this.failureSupplier.set(supplier);
    }

    public void clearFailure() {
        this.failureSupplier.set(null);
    }

    public Prompt getLastReceivedPrompt() {
        return lastReceivedPrompt.get();
    }

    public int getCallCount() {
        return callCount.get();
    }

    @Override
    public String generateReview(Prompt prompt) {
        callCount.incrementAndGet();
        lastReceivedPrompt.set(prompt);

        Supplier<? extends RuntimeException> supplier = failureSupplier.get();
        if (supplier != null) {
            throw supplier.get();
        }
        return cannedResponse.get();
    }
}
