package dev.pragent.service;

import dev.pragent.domain.Config;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.RunReport;
import dev.pragent.fake.FakeGitHubApi;
import dev.pragent.fake.FakeLlmClient;
import dev.pragent.fixture.TestFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Компонентные тесты главного оркестратора {@link ReviewService} на базе In-Memory Fakes (FT-02..FT-08, NFT-01..NFT-05).
 */
class ReviewServiceTest {

    private static final List<PullRequestFile> STANDARD_JAVA_FILES = List.of(
            TestFixtures.addedJavaFile("src/OrderService.java", "public class OrderService { public int calc(int a) { return a + 1; } }")
    );

    private static final List<PullRequestFile> TRIVIAL_AND_LOCK_FILES = List.of(
            new PullRequestFile("package-lock.json", "modified", 100, 50, "@@ +1,2 @@\n+\"v\": 1"),
            new PullRequestFile("src/UserDto.java", "added", 8, 0, TestFixtures.TRIVIAL_DTO_PATCH)
    );

    private static final List<PullRequestFile> GITIGNORE_NOISE_FILES = List.of(
            TestFixtures.addedJavaFile("target/app.jar", "binary-jar-content")
    );

    private static final List<PullRequestFile> SECRET_CONTAINING_FILES = List.of(
            TestFixtures.addedJavaFile("src/Client.java", "public class Client { String password = \"MyTopSecretPass99!\"; }")
    );

    private FakeGitHubApi fakeGitHubApi;
    private FakeLlmClient fakeLlmClient;
    private ReviewService reviewService;
    private Config defaultConfig;

    @BeforeEach
    void setUp() {
        fakeGitHubApi = new FakeGitHubApi();
        fakeLlmClient = new FakeLlmClient();
        SecretRedactor secretRedactor = new SecretRedactor();
        reviewService = new ReviewService(
                fakeGitHubApi,
                fakeLlmClient,
                new DiffPreparer(secretRedactor),
                secretRedactor,
                new PromptBuilder(),
                new ReviewParser(),
                new CommentFormatter()
        );
        defaultConfig = TestFixtures.defaultConfig();
    }

    @Test
    @DisplayName("TC-20 [FT-02]: Пропуск чернового PR (isDraft == true) без вызова LLM и без публикации комментария")
    void shouldSkipDraftPullRequestWithoutCallingLlm() {
        fakeGitHubApi.setPullRequestInfo(TestFixtures.draftPr());

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.SKIPPED);
        assertThat(fakeLlmClient.getCallCount()).isZero();
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isZero();
    }

    @Test
    @DisplayName("TC-21 [FT-04]: Пропуск PR, если после фильтрации не осталось ни файлов для LLM, ни локальных замечаний")
    void shouldSkipPullRequestWhenNoReviewableFilesAndNoLocalFindings() {
        givenActivePrWithFiles(TRIVIAL_AND_LOCK_FILES);

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.SKIPPED);
        assertThat(fakeLlmClient.getCallCount()).isZero();
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isZero();
    }

    @Test
    @DisplayName("TC-22 [FT-03, FT-07]: Публикация замечаний без вызова LLM, если в PR попали только мусорные файлы из .gitignore")
    void shouldPublishReviewWithLocalFindingsWithoutCallingLlmWhenOnlyGitignoreNoisePresent() {
        givenActivePrWithFiles(GITIGNORE_NOISE_FILES);

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.PUBLISHED);
        assertThat(fakeLlmClient.getCallCount()).isZero();
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isEqualTo(1);
        assertThat(report.formattedMarkdown()).startsWith(CommentFormatter.COMMENT_MARKER).contains("target/app.jar", ".gitignore");
    }

    @Test
    @DisplayName("TC-23 [FT-08]: Создание нового сводного комментария (POST), если комментария бота ещё нет")
    void shouldCreateNewIssueCommentWhenNoExistingBotCommentFound() {
        givenActivePrWithFiles(STANDARD_JAVA_FILES);

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.PUBLISHED);
        assertThat(report.updatedExistingComment()).isFalse();
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isEqualTo(1);
        assertThat(fakeGitHubApi.getUpdateCommentCallCount()).isZero();
    }

    @Test
    @DisplayName("TC-24 [FT-08, NFT-05]: Идемпотентное обновление (PATCH) существующего комментария с маркером <!-- ai-pr-review-agent -->")
    void shouldUpdateExistingIssueCommentWhenMarkerFound() {
        givenActivePrWithFiles(STANDARD_JAVA_FILES);
        fakeGitHubApi.addExistingComment(TestFixtures.humanComment(101L));
        fakeGitHubApi.addExistingComment(TestFixtures.existingBotComment(777L));

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.PUBLISHED);
        assertThat(report.updatedExistingComment()).isTrue();
        assertThat(report.commentId()).isEqualTo(777L);
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isZero();
        assertThat(fakeGitHubApi.getUpdateCommentCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("TC-25 [NFT-01]: Сквозное маскирование секретов как в описании PR, так и в патчах файлов перед отправкой в LLM")
    void shouldRedactSecretsInPrBodyAndFilePatchesBeforeSendingToLlm() {
        fakeGitHubApi.setPullRequestInfo(TestFixtures.activePr("Sec PR", "Token: ghp_1234567890abcdefghijklmnopqrstuv"));
        fakeGitHubApi.setFiles(SECRET_CONTAINING_FILES);

        reviewService.runReview(defaultConfig);

        assertThat(fakeLlmClient.getLastReceivedPrompt().userPrompt())
                .doesNotContain("ghp_1234567890abcdefghijklmnopqrstuv", "MyTopSecretPass99!")
                .contains("[REDACTED]");
    }

    @Test
    @DisplayName("TC-26 [FT-08]: Режим --dry-run возвращает DRY_RUN_SUCCESS и не модифицирует комментарии в GitHub")
    void shouldNotTouchGitHubCommentsInDryRunMode() {
        givenActivePrWithFiles(STANDARD_JAVA_FILES);

        RunReport report = reviewService.runReview(TestFixtures.dryRunConfig());

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.DRY_RUN_SUCCESS);
        assertThat(report.formattedMarkdown()).startsWith(CommentFormatter.COMMENT_MARKER);
        assertThat(fakeGitHubApi.getCreateCommentCallCount()).isZero();
        assertThat(fakeGitHubApi.getUpdateCommentCallCount()).isZero();
    }

    @Test
    @DisplayName("TC-27 [NFT-03]: Политика Fail-Open при падении LLM или невалидном JSON-ответе")
    void shouldFailOpenWhenLlmThrowsExceptionOrReturnsCorruptedNonJson() {
        givenActivePrWithFiles(STANDARD_JAVA_FILES);
        fakeLlmClient.setFailureSupplier(() -> new RuntimeException("HTTP 503 Service Unavailable"));

        RunReport reportOnException = reviewService.runReview(defaultConfig);
        assertThat(reportOnException.status()).isEqualTo(RunReport.RunStatus.FAILED);
        assertThat(reportOnException.reason()).contains("503");

        fakeLlmClient.clearFailure();
        fakeLlmClient.setCannedResponse("Извините, я не могу вернуть JSON сейчас.");

        RunReport reportOnCorruptedJson = reviewService.runReview(defaultConfig);
        assertThat(reportOnCorruptedJson.status()).isEqualTo(RunReport.RunStatus.FAILED);
    }

    @Test
    @DisplayName("TC-28 [NFT-03]: Политика Fail-Open при ошибке обращения к GitHub API")
    void shouldFailOpenWhenGitHubApiThrowsException() {
        fakeGitHubApi.setFailureSupplier(() -> new RuntimeException("GitHub API HTTP 502 Bad Gateway"));

        RunReport report = reviewService.runReview(defaultConfig);

        assertThat(report.status()).isEqualTo(RunReport.RunStatus.FAILED);
        assertThat(report.reason()).contains("502");
    }

    private void givenActivePrWithFiles(List<PullRequestFile> files) {
        fakeGitHubApi.setPullRequestInfo(TestFixtures.activePr("Standard PR", "PR Description"));
        fakeGitHubApi.setFiles(files);
    }
}
