package dev.pragent.service;

import dev.pragent.domain.Config;
import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.ReviewResult;
import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unit-тесты подготовки, фильтрации и классификации диффа {@link DiffPreparer} (FT-03, FT-04, FT-05).
 */
class DiffPreparerTest {

    private final DiffPreparer diffPreparer = new DiffPreparer(new SecretRedactor());
    private final Config defaultConfig = TestFixtures.defaultConfig();

    @ParameterizedTest(name = "TC-09 [FT-03]: Артефакт {0} -> GITIGNORE_NOISE + замечание MAJOR")
    @ValueSource(strings = {
            "build/libs/app.jar",
            "target/classes/dev/App.class",
            ".idea/workspace.xml",
            "logs/application.log",
            "dist/bundle.js",
            "node_modules/lodash/index.js"
    })
    @DisplayName("TC-09 [FT-03]: Параметризованная детекция .gitignore-шума как замечаний MAJOR без отправки в LLM")
    void shouldDetectGitignoreNoiseAndCreateLocalFindingsWithoutSendingToLlm(String noisyPath) {
        PreparedDiff prepared = diffPreparer.prepare(List.of(TestFixtures.addedJavaFile(noisyPath, "artifact")), defaultConfig);

        assertThat(prepared.includedFiles()).isEmpty();
        assertThat(prepared.skippedFiles()).singleElement()
                .extracting(PreparedDiff.SkippedFile::reason)
                .isEqualTo(PreparedDiff.SkipReason.GITIGNORE_NOISE);
        assertThat(prepared.localFindings()).singleElement()
                .satisfies(finding -> {
                    assertThat(finding.severity()).isEqualTo(ReviewResult.Severity.MAJOR);
                    assertThat(finding.category()).isEqualTo(ReviewResult.Category.MAINTAINABILITY);
                    assertThat(finding.suggestion().toLowerCase()).contains(".gitignore");
                });
    }

    @ParameterizedTest(name = "TC-10 [FT-04]: Файл {0} (status={1}) -> пропуск с причиной {3}")
    @MethodSource("nonBusinessFilesSource")
    @DisplayName("TC-10 [FT-04]: Параметризованный пропуск удалённых файлов, бинарников и lock-файлов без замечаний")
    void shouldSkipRemovedBinaryAndLockFilesWithoutFindings(
            String filename,
            String status,
            String patch,
            PreparedDiff.SkipReason expectedReason
    ) {
        PreparedDiff prepared = diffPreparer.prepare(List.of(new PullRequestFile(filename, status, 10, 10, patch)), defaultConfig);

        assertThat(prepared.includedFiles()).isEmpty();
        assertThat(prepared.localFindings()).isEmpty();
        assertThat(prepared.skippedFiles()).singleElement()
                .extracting(PreparedDiff.SkippedFile::reason)
                .isEqualTo(expectedReason);
    }

    @ParameterizedTest(name = "TC-11 [FT-04]: Тривиальный файл {0} -> пропуск с причиной {2}")
    @MethodSource("trivialJavaFilesSource")
    @DisplayName("TC-11 [FT-04]: Параметризованный пропуск сгенерированных мапперов и простых POJO/DTO без бизнес-логики")
    void shouldSkipGeneratedMappersAndTrivialDtoWithoutLogicAnnotations(
            String filename,
            String patch,
            PreparedDiff.SkipReason expectedReason
    ) {
        PreparedDiff prepared = diffPreparer.prepare(List.of(new PullRequestFile(filename, "added", 12, 0, patch)), defaultConfig);

        assertThat(prepared.includedFiles()).isEmpty();
        assertThat(prepared.skippedFiles()).singleElement()
                .extracting(PreparedDiff.SkippedFile::reason)
                .isEqualTo(expectedReason);
    }

    @ParameterizedTest(name = "TC-12 [FT-04]: DTO/POJO с аннотацией {1} ({0}) включается в отправку LLM")
    @MethodSource("annotatedDtoSource")
    @DisplayName("TC-12 [FT-04]: Параметризованная проверка включения DTO и POJO при наличии аннотаций, расширяющих логику")
    void shouldIncludeDtoAndPojoWhenTheyContainLogicExpandingAnnotations(String filename, String annotationLine) {
        PreparedDiff prepared = diffPreparer.prepare(List.of(TestFixtures.annotatedDtoFile(filename, annotationLine)), defaultConfig);

        assertThat(prepared.includedFiles()).singleElement()
                .extracting(PreparedDiff.PreparedFile::filename)
                .isEqualTo(filename);
    }

    @Test
    @DisplayName("TC-13 [FT-05]: Контроль лимита maxFiles (20 файлов) и генерация замечания о слишком большом PR")
    void shouldEnforceMaxFilesLimitAndAddOversizedPrFinding() {
        PreparedDiff prepared = diffPreparer.prepare(TestFixtures.generateServiceFiles(25), defaultConfig);

        assertThat(prepared.includedFiles()).hasSize(20);
        assertThat(prepared.truncated()).isTrue();
        assertThat(prepared.skippedFiles()).hasSize(5)
                .allMatch(skipped -> skipped.reason() == PreparedDiff.SkipReason.MAX_FILES_BUDGET_EXCEEDED);
        assertThat(prepared.localFindings())
                .anyMatch(finding -> finding.category() == ReviewResult.Category.MAINTAINABILITY);
    }

    @Test
    @DisplayName("TC-14 [FT-05]: Обрезка слишком длинного патча файла с маркером ...[TRUNCATED]... и контроль суммарного бюджета символов")
    void shouldTruncateOversizedFilePatchAndRespectTotalDiffCharsBudget() {
        Config tightConfig = TestFixtures.configWithLimits(20, 100, 180, false);

        PreparedDiff prepared = diffPreparer.prepare(TestFixtures.oversizedPatchFiles(), tightConfig);

        assertThat(prepared.truncated()).isTrue();
        assertThat(prepared.includedFiles().getFirst().sanitizedPatch()).endsWith("...[TRUNCATED]...");
        assertThat(prepared.skippedFiles())
                .anyMatch(s -> s.reason() == PreparedDiff.SkipReason.TOTAL_CHARS_BUDGET_EXCEEDED);
    }

    private static Stream<Arguments> nonBusinessFilesSource() {
        return Stream.of(
                Arguments.of("src/OldService.java", "removed", "@@ -1,50 +0,0 @@", PreparedDiff.SkipReason.REMOVED),
                Arguments.of("assets/logo.png", "added", null, PreparedDiff.SkipReason.BINARY_OR_EMPTY_PATCH),
                Arguments.of("package-lock.json", "modified", "@@ -1,5 +1,5 @@\n+\"lockVersion\": 3", PreparedDiff.SkipReason.LOCK_FILE),
                Arguments.of("gradle.lockfile", "modified", "@@ -1,2 +1,2 @@\n+dep=1.0", PreparedDiff.SkipReason.LOCK_FILE),
                Arguments.of("Cargo.lock", "modified", "@@ -1,2 +1,2 @@\n+version=1", PreparedDiff.SkipReason.LOCK_FILE)
        );
    }

    private static Stream<Arguments> trivialJavaFilesSource() {
        String dtoWithDeletedAnnotationOnly = """
                @@ -1,6 +1,5 @@
                 public class UserRequest {
                -    @NotNull
                     private String username;
                +    private String nickname;
                 }
                """;
        return Stream.of(
                Arguments.of("src/main/java/dev/pragent/mapper/UserMapperImpl.java", TestFixtures.GENERATED_MAPPER_PATCH, PreparedDiff.SkipReason.GENERATED_CODE),
                Arguments.of("src/main/java/dev/pragent/dto/UserDto.java", TestFixtures.TRIVIAL_DTO_PATCH, PreparedDiff.SkipReason.TRIVIAL_DTO_OR_POJO),
                Arguments.of("src/main/java/dev/pragent/dto/UserRequest.java", dtoWithDeletedAnnotationOnly, PreparedDiff.SkipReason.TRIVIAL_DTO_OR_POJO),
                Arguments.of("src/main/java/dev/pragent/dto/UserResponse.java", TestFixtures.TRIVIAL_DTO_PATCH, PreparedDiff.SkipReason.TRIVIAL_DTO_OR_POJO)
        );
    }

    private static Stream<Arguments> annotatedDtoSource() {
        return Stream.of(
                Arguments.of("src/main/java/dev/pragent/dto/OrderDto.java", "@NotNull"),
                Arguments.of("src/main/java/dev/pragent/dto/CreateUserRequest.java", "@Valid"),
                Arguments.of("src/main/java/dev/pragent/dto/OrderResponse.java", "@JsonProperty(\"order_code\")"),
                Arguments.of("src/main/java/dev/pragent/model/PaymentPojo.java", "@Entity"),
                Arguments.of("src/main/java/dev/pragent/dto/TransactionalDto.java", "@Transactional")
        );
    }
}
