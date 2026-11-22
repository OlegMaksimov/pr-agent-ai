package dev.pragent.service;

import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты сервиса маскирования секретов {@link SecretRedactor} (NFT-01, NFT-06).
 */
class SecretRedactorTest {

    private static final SecretRedactor.RedactionRule CUSTOM_CORP_RULE = new SecretRedactor.RedactionRule(
            "CORP_INTERNAL_SECRET",
            Pattern.compile("CORP-SECRET-[0-9]{6}"),
            "[REDACTED]"
    );

    private final SecretRedactor redactor = new SecretRedactor();

    @Test
    @DisplayName("TC-05 [NFT-01]: Маскирование многострочных приватных PEM-ключей")
    void shouldRedactPemPrivateKeyBlocks() {
        SecretRedactor.RedactionResult result = redactor.redact(TestFixtures.PEM_PRIVATE_KEY_PATCH);

        assertThat(result.redactedCount()).isGreaterThanOrEqualTo(1);
        assertThat(result.sanitizedText())
                .contains("[REDACTED]")
                .doesNotContain("BEGIN RSA PRIVATE KEY", "MIIEowIBAAKCAQEAw1234567890abcdef");
    }

    @ParameterizedTest(name = "TC-06 [NFT-01]: Маскирование токена провайдера ({0})")
    @MethodSource("providerTokensSource")
    @DisplayName("TC-06 [NFT-01]: Параметризованная проверка маскирования токенов GitHub, OpenAI и AWS")
    void shouldRedactGitHubOpenAiAndAwsTokens(String tokenType, String rawLine, String secretValue) {
        SecretRedactor.RedactionResult result = redactor.redact(rawLine);

        assertThat(result.redactedCount()).as(tokenType).isGreaterThanOrEqualTo(1);
        assertThat(result.sanitizedText()).doesNotContain(secretValue).contains("[REDACTED]");
    }

    @ParameterizedTest(name = "TC-07 [NFT-01]: Маскирование заголовка/присваивания ({0})")
    @MethodSource("secretAssignmentsSource")
    @DisplayName("TC-07 [NFT-01]: Параметризованная проверка маскирования Bearer и присваиваний password/secret/api_key/vault_token")
    void shouldRedactBearerHeadersAndSecretAssignments(String secretKind, String rawSnippet, String sensitivePart) {
        SecretRedactor.RedactionResult result = redactor.redact(rawSnippet);

        assertThat(result.redactedCount()).as(secretKind).isGreaterThanOrEqualTo(1);
        assertThat(result.sanitizedText()).doesNotContain(sensitivePart).contains("[REDACTED]");
    }

    @Test
    @DisplayName("TC-08 [NFT-06]: Поддержка кастомных декларативных правил маскирования (Open/Closed Principle)")
    void shouldSupportCustomDeclarativeRedactionRules() {
        SecretRedactor customRedactor = new SecretRedactor(List.of(CUSTOM_CORP_RULE));

        SecretRedactor.RedactionResult result = customRedactor.redact("token = CORP-SECRET-654321");

        assertThat(result.redactedCount()).isEqualTo(1);
        assertThat(result.sanitizedText()).isEqualTo("token = [REDACTED]");
    }

    private static Stream<Arguments> providerTokensSource() {
        return Stream.of(
                Arguments.of("GitHub Classic PAT", "ghToken = ghp_1234567890abcdefghijklmnopqrstuv", "ghp_1234567890abcdefghijklmnopqrstuv"),
                Arguments.of("GitHub Fine-Grained PAT", "finePat = github_pat_11AABBCC_0123456789abcdefghijklmnop", "github_pat_11AABBCC_0123456789abcdefghijklmnop"),
                Arguments.of("OpenAI API Key", "openai = sk-proj-1234567890abcdefghijklmnop", "sk-proj-1234567890abcdefghijklmnop"),
                Arguments.of("AWS Access Key ID", "awsKey = AKIAIOSFODNN7EXAMPLE", "AKIAIOSFODNN7EXAMPLE")
        );
    }

    private static Stream<Arguments> secretAssignmentsSource() {
        return Stream.of(
                Arguments.of("Authorization Bearer JWT", "Authorization: Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.payload.signature", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9"),
                Arguments.of("Password assignment", "password = \"SuperSecretPassword123!\"", "SuperSecretPassword123!"),
                Arguments.of("API Key assignment", "api_key: 'my_private_api_key_998877'", "my_private_api_key_998877"),
                Arguments.of("Vault Token assignment", "vault_token = \"hvs.CAESIJ1234567890abcdef\"", "hvs.CAESIJ1234567890abcdef")
        );
    }
}
