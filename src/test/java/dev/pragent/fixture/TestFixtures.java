package dev.pragent.fixture;

import dev.pragent.domain.Config;
import dev.pragent.domain.IssueComment;
import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.domain.ReviewResult;
import dev.pragent.service.CommentFormatter;

import java.util.ArrayList;
import java.util.List;

/**
 * Фабрика тестовых данных (Object Mother / Test Fixtures) для лаконичных и читаемых тестов.
 */
public final class TestFixtures {

    public static final String REPO = "roman/backend";
    public static final int PR_NUMBER = 7;

    public static final String PEM_PRIVATE_KEY_PATCH = """
            @@ -1,3 +1,7 @@
            +String key = \"\"\"
            +-----BEGIN RSA PRIVATE KEY-----
            +MIIEowIBAAKCAQEAw1234567890abcdef
            +9876543210fedcbaMIIEowIBAAKCAQEAw
            +-----END RSA PRIVATE KEY-----
            +\"\"\";
            """;

    public static final String GENERATED_MAPPER_PATCH = """
            @@ -0,0 +1,12 @@
            +package dev.pragent.mapper;
            +import javax.annotation.processing.Generated;
            +@Generated("org.mapstruct.ap.MappingProcessor")
            +public class UserMapperImpl implements UserMapper {
            +    public UserDto toDto(User u) { return new UserDto(u.getName()); }
            +}
            """;

    public static final String TRIVIAL_DTO_PATCH = """
            @@ -0,0 +1,15 @@
            +package dev.pragent.dto;
            +public class UserDto {
            +    private String username;
            +    public String getUsername() { return username; }
            +    public void setUsername(String username) { this.username = username; }
            +}
            """;

    public static final String SQL_INJECTION_LLM_JSON = """
            {
              "summary": "Обнаружена критическая SQL-инъекция в сервисе оплат.",
              "verdict": "REQUEST_CHANGES",
              "findings": [
                {
                  "severity": "CRITICAL",
                  "category": "SECURITY",
                  "file": "src/PaymentService.java",
                  "line": 18,
                  "title": "Потенциальная SQL Injection",
                  "details": "Конкатенация пользовательского ввода напрямую в SQL-запрос.",
                  "suggestion": "Используйте PreparedStatement с параметрами."
                }
              ]
            }
            """;

    public static final String MARKDOWN_WRAPPED_APPROVE_JSON = """
            Конечно! Вот подробный результат ревью вашего Pull Request:
            ```json
            {
              "summary": "Код чистый, замечаний нет.",
              "verdict": "APPROVE",
              "findings": []
            }
            ```
            Если есть вопросы, обращайтесь!
            """;

    public static final String CLEAN_APPROVE_JSON = """
            {
              "summary": "Java-код корректен.",
              "verdict": "APPROVE",
              "findings": []
            }
            """;

    private TestFixtures() {
    }

    public static Config defaultConfig() {
        return configWithLimits(
                Config.DEFAULT_MAX_FILES,
                Config.DEFAULT_MAX_PATCH_CHARS_PER_FILE,
                Config.DEFAULT_MAX_TOTAL_DIFF_CHARS,
                false
        );
    }

    public static Config dryRunConfig() {
        return configWithLimits(
                Config.DEFAULT_MAX_FILES,
                Config.DEFAULT_MAX_PATCH_CHARS_PER_FILE,
                Config.DEFAULT_MAX_TOTAL_DIFF_CHARS,
                true
        );
    }

    public static Config configWithLimits(int maxFiles, int maxPatchChars, int maxTotalChars, boolean dryRun) {
        return new Config(
                REPO,
                PR_NUMBER,
                Config.DEFAULT_GITHUB_API_URL,
                "ghp_test_token",
                Config.DEFAULT_LLM_API_URL,
                "sk-test-key",
                Config.DEFAULT_LLM_MODEL,
                maxFiles,
                maxPatchChars,
                maxTotalChars,
                dryRun,
                false,
                null,
                null,
                null
        );
    }

    public static PullRequestInfo activePr(String title, String body) {
        return new PullRequestInfo(PR_NUMBER, title, body, "contributor", false, "main", "feature/branch", "sha123");
    }

    public static PullRequestInfo draftPr() {
        return new PullRequestInfo(PR_NUMBER, "WIP: Draft", "Draft body", "contributor", true, "main", "feature/wip", "sha000");
    }

    public static PullRequestFile addedJavaFile(String filename, String codeLine) {
        return new PullRequestFile(filename, "added", 10, 0, "@@ -0,0 +1,5 @@\n+" + codeLine);
    }

    public static PullRequestFile annotatedDtoFile(String filename, String annotationLine) {
        String patch = """
                @@ -0,0 +1,10 @@
                +package dev.pragent.dto;
                +%s
                +public class CustomDto {
                +    private String value;
                +}
                """.formatted(annotationLine);
        return new PullRequestFile(filename, "added", 10, 0, patch);
    }

    public static List<PullRequestFile> generateServiceFiles(int count) {
        List<PullRequestFile> result = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            result.add(addedJavaFile(
                    "src/main/java/dev/pragent/service/Service" + i + ".java",
                    "public void executeLogic" + i + "() { int a = " + i + " * 2; }"
            ));
        }
        return result;
    }

    public static List<PullRequestFile> oversizedPatchFiles() {
        return List.of(
                new PullRequestFile("src/ServiceA.java", "modified", 20, 0, "@@ -1,10 +1,20 @@\n+" + "A".repeat(250)),
                new PullRequestFile("src/ServiceB.java", "modified", 20, 0, "@@ -1,10 +1,20 @@\n+" + "B".repeat(250)),
                new PullRequestFile("src/ServiceC.java", "modified", 20, 0, "@@ -1,10 +1,20 @@\n+" + "C".repeat(250))
        );
    }

    public static PreparedDiff samplePreparedDiff() {
        return new PreparedDiff(
                List.of(new PreparedDiff.PreparedFile(
                        "src/OrderService.java",
                        "modified",
                        12,
                        4,
                        "@@ -0,0 +1,5 @@\n+public void pay(String sql) { stmt.execute(sql); }",
                        false
                )),
                List.of(new PreparedDiff.SkippedFile("src/OrderDto.java", PreparedDiff.SkipReason.TRIVIAL_DTO_OR_POJO)),
                List.of(),
                false,
                120,
                1
        );
    }

    public static ReviewResult.Finding gitignoreFinding(String filename) {
        return new ReviewResult.Finding(
                ReviewResult.Severity.MAJOR,
                ReviewResult.Category.MAINTAINABILITY,
                filename,
                null,
                "В PR попал артефакт сборки",
                "Файл " + filename + " не должен храниться в репозитории.",
                "Удалите файл из Git и добавьте в .gitignore."
        );
    }

    public static ReviewResult sampleReviewResultWithBug() {
        return new ReviewResult(
                "Требуется исправить обработку транзакций.",
                ReviewResult.Verdict.REQUEST_CHANGES,
                List.of(new ReviewResult.Finding(
                        ReviewResult.Severity.MAJOR,
                        ReviewResult.Category.BUG,
                        "src/OrderService.java",
                        45,
                        "Отсутствует проверка на null",
                        "Вызов order.getItems() может выбросить NPE.",
                        "Добавьте проверку Objects.requireNonNull."
                ))
        );
    }

    public static IssueComment existingBotComment(long id) {
        return new IssueComment(id, CommentFormatter.COMMENT_MARKER + "\nСтарое ревью бота", "ai-pr-review-bot");
    }

    public static IssueComment humanComment(long id) {
        return new IssueComment(id, "Комментарий от человека", "roman");
    }
}
