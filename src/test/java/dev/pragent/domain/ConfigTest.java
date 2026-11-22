package dev.pragent.domain;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit-тесты загрузки и валидации конфигурации {@link Config} (FT-01, NFT-01).
 */
class ConfigTest {

    private static final String CONFIG_MAP_CONTENT = """
            repo=roman/from-configmap
            pr.number=10
            llm.model=gemini-4-argon
            max.files=15
            max.patch.chars.per.file=3000
            """;

    private static final String VAULT_SECRETS_CONTENT = """
            github.token=ghp_from_vault_secret_store_1234567890
            llm.api.key=sk-from-vault-secret-store-1234567890
            """;

    private static final Map<String, String> SECRET_ENV = Map.of(
            "GITHUB_TOKEN", "ghp_super_secret_token_value_123456789",
            "LLM_API_KEY", "sk-live-super-secret-llm-key-987654321"
    );

    @Test
    @DisplayName("TC-01 [FT-01]: Загрузка дефолтных значений при передаче только обязательных repo и prNumber")
    void shouldLoadDefaultValuesWhenOnlyRequiredParamsProvided() {
        Config config = Config.load(new String[]{"--repo", "roman/backend-core", "--pr", "12"}, Map.of());

        assertThat(config.repo()).isEqualTo("roman/backend-core");
        assertThat(config.prNumber()).isEqualTo(12);
        assertThat(config.llmModel()).isEqualTo(Config.DEFAULT_LLM_MODEL);
        assertThat(config.maxFiles()).isEqualTo(Config.DEFAULT_MAX_FILES);
        assertThat(config.maxPatchCharsPerFile()).isEqualTo(Config.DEFAULT_MAX_PATCH_CHARS_PER_FILE);
        assertThat(config.maxTotalDiffChars()).isEqualTo(Config.DEFAULT_MAX_TOTAL_DIFF_CHARS);
        assertThat(config.dryRun()).isFalse();
    }

    @ParameterizedTest(name = "TC-02 [FT-01]: Уровень иерархии ({0}) -> ожидается {2}")
    @MethodSource("hierarchyScenariosProvider")
    @DisplayName("TC-02 [FT-01]: Параметризованная проверка иерархии ConfigMap -> Vault -> Env -> CLI")
    void shouldApplyConfigurationHierarchyFromConfigMapVaultEnvAndCli(
            String levelDescription,
            Function<Config, Object> extractor,
            Object expectedValue,
            @TempDir Path tempDir
    ) throws IOException {
        Config config = loadHierarchicalConfig(tempDir);

        assertThat(extractor.apply(config)).as(levelDescription).isEqualTo(expectedValue);
    }

    @Test
    @DisplayName("TC-03 [NFT-01]: Метод Config.toString() обязан маскировать секреты маркером [REDACTED]")
    void shouldRedactSecretsInToString() {
        Config config = Config.load(new String[]{"--repo", "roman/app", "--pr", "1"}, SECRET_ENV);

        assertThat(config.toString())
                .contains("githubToken=[REDACTED]", "llmApiKey=[REDACTED]")
                .doesNotContain("ghp_super_secret_token_value_123456789", "sk-live-super-secret-llm-key-987654321");
    }

    @ParameterizedTest(name = "TC-04 [FT-01]: Невалидные аргументы ({0}) -> IllegalArgumentException")
    @MethodSource("invalidCliArgsProvider")
    @DisplayName("TC-04 [FT-01]: Параметризованная проверка валидации некорректных параметров repo и prNumber")
    void shouldThrowIllegalArgumentExceptionWhenRequiredRepoOrPrMissingOrInvalid(String caseDescription, String[] invalidArgs) {
        assertThatThrownBy(() -> Config.load(invalidArgs, Map.of()))
                .as(caseDescription)
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Config loadHierarchicalConfig(Path tempDir) throws IOException {
        Path configMapFile = Files.writeString(tempDir.resolve("pr-agent.properties"), CONFIG_MAP_CONTENT);
        Path vaultFile = Files.writeString(tempDir.resolve("vault-secrets.properties"), VAULT_SECRETS_CONTENT);
        String[] args = {"--config", configMapFile.toString(), "--secrets-file", vaultFile.toString(), "--pr", "99", "--dry-run"};
        return Config.load(args, Map.of("MAX_FILES", "10"));
    }

    private static Stream<Arguments> hierarchyScenariosProvider() {
        return Stream.of(
                Arguments.of("ConfigMap: repo", (Function<Config, Object>) Config::repo, "roman/from-configmap"),
                Arguments.of("ConfigMap: llm.model", (Function<Config, Object>) Config::llmModel, "gemini-4-argon"),
                Arguments.of("Vault: github.token", (Function<Config, Object>) Config::githubToken, "ghp_from_vault_secret_store_1234567890"),
                Arguments.of("Vault: llm.api.key", (Function<Config, Object>) Config::llmApiKey, "sk-from-vault-secret-store-1234567890"),
                Arguments.of("Env overrides ConfigMap: MAX_FILES", (Function<Config, Object>) Config::maxFiles, 10),
                Arguments.of("CLI overrides ConfigMap: --pr", (Function<Config, Object>) Config::prNumber, 99),
                Arguments.of("CLI flag: --dry-run", (Function<Config, Object>) Config::dryRun, true)
        );
    }

    private static Stream<Arguments> invalidCliArgsProvider() {
        return Stream.of(
                Arguments.of("Отсутствует --repo", new String[]{"--pr", "10"}),
                Arguments.of("Отсутствует --pr", new String[]{"--repo", "roman/app"}),
                Arguments.of("Некорректный --pr 0", new String[]{"--repo", "roman/app", "--pr", "0"}),
                Arguments.of("Отрицательный --pr -5", new String[]{"--repo", "roman/app", "--pr", "-5"})
        );
    }
}
