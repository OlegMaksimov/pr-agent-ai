package dev.pragent.service;

import dev.pragent.domain.Config;
import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestFile;
import dev.pragent.domain.ReviewResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Сервис подготовки, классификации и фильтрации диффа Pull Request (FT-03, FT-04, FT-05, NFT-01).
 * <p>
 * Выполняет конвейер (Pipeline) подготовки файлов перед сборкой промпта:
 * <ol>
 *     <li>Детектирует «шум» и артефакты сборки/IDE, забытые в {@code .gitignore}, исключает их из LLM и создаёт замечание (FT-03).</li>
 *     <li>Фильтрует удалённые файлы, бинарники, lock-файлы, {@code @Generated}-мапперы и простые {@code POJO/DTO} без логики,
 *     но оставляет {@code POJO/DTO}, если они содержат аннотации, расширяющие логику ({@code @Valid}, {@code @NotNull}, {@code @JsonProperty}, {@code @Entity} и т.д.) (FT-04).</li>
 *     <li>Применяет бюджет лимитов ({@code maxFiles}, {@code maxPatchCharsPerFile}, {@code maxTotalDiffChars}) и формирует замечание, если PR слишком большой (FT-05).</li>
 *     <li>Делегирует маскирование секретов в патчах компоненту {@link SecretRedactor} (NFT-01).</li>
 * </ol>
 */
public class DiffPreparer {

    /** Суффикс, добавляемый к обрезанному патчу файла при превышении лимита символов (FT-05). */
    public static final String TRUNCATED_SUFFIX = "\n...[TRUNCATED]...";

    private static final Set<String> LOCK_FILE_NAMES = Set.of(
            "package-lock.json",
            "yarn.lock",
            "pnpm-lock.yaml",
            "cargo.lock",
            "gradle.lockfile",
            "poetry.lock",
            "go.sum",
            "composer.lock",
            "gemfile.lock"
    );

    private static final List<Predicate<String>> GITIGNORE_NOISE_RULES = List.of(
            path -> path.startsWith("build/") || path.contains("/build/"),
            path -> path.startsWith("target/") || path.contains("/target/"),
            path -> path.startsWith("dist/") || path.contains("/dist/"),
            path -> path.startsWith("node_modules/") || path.contains("/node_modules/"),
            path -> path.startsWith(".idea/") || path.contains("/.idea/"),
            path -> path.startsWith(".gradle/") || path.contains("/.gradle/"),
            path -> path.startsWith("out/") || path.contains("/out/"),
            path -> path.endsWith(".class") || path.endsWith(".jar") || path.endsWith(".war")
                    || path.endsWith(".exe") || path.endsWith(".dll") || path.endsWith(".so")
                    || path.endsWith(".log") || path.endsWith(".iml")
    );

    private static final Pattern GENERATED_CODE_PATTERN = Pattern.compile(
            "(@Generated\\b|@javax\\.annotation\\.processing\\.Generated\\b|@jakarta\\.annotation\\.Generated\\b)"
    );

    private static final Pattern DTO_OR_POJO_FILENAME_PATTERN = Pattern.compile(
            "(?i).*(Dto|Pojo|Vo|Record|Request|Response)\\.java$"
    );

    private static final Pattern LOGIC_EXPANDING_ANNOTATION_PATTERN = Pattern.compile(
            "@(Valid|Validated|NotNull|NotBlank|NotEmpty|Size|Min|Max|DecimalMin|DecimalMax|Pattern|Email|Positive|PositiveOrZero|Negative|"
                    + "JsonProperty|JsonFormat|JsonIgnore|JsonInclude|JsonCreator|JsonSerialize|JsonDeserialize|"
                    + "Entity|Table|Id|GeneratedValue|Column|ManyToOne|OneToMany|OneToOne|ManyToMany|JoinColumn|Transactional|"
                    + "PrePersist|PreUpdate|PostLoad)\\b"
    );

    private static final Pattern BUSINESS_LOGIC_CONTROL_FLOW_PATTERN = Pattern.compile(
            "\\b(if|for|while|switch|try|catch|throw|Stream\\.of|\\.stream\\()\\b"
    );

    /** Декларативная цепочка правил классификации файла до применения лимитов бюджета (Open/Closed Principle). */
    private static final List<FileClassificationRule> CLASSIFICATION_RULES = List.of(
            new FileClassificationRule((file, path) -> isRemoved(file), PreparedDiff.SkipReason.REMOVED),
            new FileClassificationRule((file, path) -> isGitignoreNoise(path), PreparedDiff.SkipReason.GITIGNORE_NOISE),
            new FileClassificationRule((file, path) -> isBinaryOrEmptyPatch(file), PreparedDiff.SkipReason.BINARY_OR_EMPTY_PATCH),
            new FileClassificationRule((file, path) -> isLockFile(path), PreparedDiff.SkipReason.LOCK_FILE),
            new FileClassificationRule((file, path) -> isGeneratedCode(path, file.patch()), PreparedDiff.SkipReason.GENERATED_CODE),
            new FileClassificationRule((file, path) -> isTrivialDtoOrPojo(path, file.patch()), PreparedDiff.SkipReason.TRIVIAL_DTO_OR_POJO)
    );

    /** Компонент для маскирования секретов внутри текстовых патчей файлов. */
    private final SecretRedactor secretRedactor;

    /**
     * Создаёт экземпляр {@link DiffPreparer} с внедрённым {@link SecretRedactor}.
     *
     * @param secretRedactor сервис маскирования секретов
     */
    public DiffPreparer(SecretRedactor secretRedactor) {
        this.secretRedactor = secretRedactor;
    }

    /**
     * Классифицирует файлы PR, отфильтровывает файлы без бизнес-логики, формирует локальные замечания
     * по {@code .gitignore}-шуму и размеру PR, обрезает патчи по лимитам и маскирует секреты.
     *
     * @param files  сырой список изменённых файлов из GitHub API
     * @param config конфигурация с лимитами размера диффа
     * @return подготовленный объект {@link PreparedDiff}
     */
    public PreparedDiff prepare(List<PullRequestFile> files, Config config) {
        DiffAccumulator accumulator = new DiffAccumulator(config);
        Optional.ofNullable(files)
                .orElseGet(List::of)
                .stream()
                .forEach(file -> processSingleFile(file, accumulator));
        return accumulator.toPreparedDiff();
    }

    /**
     * Обрабатывает один файл из Pull Request: классифицирует на предмет пропуска, проверяет бюджет лимитов,
     * маскирует секреты и добавляет файл либо в список отправки в LLM, либо в список пропущенных.
     *
     * @param file проверяемый файл из PR
     * @param acc  аккумулятор состояния подготовки диффа
     */
    private void processSingleFile(PullRequestFile file, DiffAccumulator acc) {
        String normalizedPath = normalizePath(file.filename());

        Optional<PreparedDiff.SkipReason> preBudgetSkip = classifyFileSkipReason(file, normalizedPath);
        if (preBudgetSkip.isPresent()) {
            acc.recordSkippedFile(file.filename(), preBudgetSkip.get());
            return;
        }

        Optional<PreparedDiff.SkipReason> budgetSkip = acc.checkBudgetSkipReason();
        if (budgetSkip.isPresent()) {
            acc.recordBudgetExceeded(file.filename(), budgetSkip.get());
            return;
        }

        acc.includeSanitizedFile(file, secretRedactor.redact(file.patch()));
    }

    /**
     * Прогоняет файл по декларативной цепочке правил классификации {@link #CLASSIFICATION_RULES} через Stream API.
     *
     * @param file           проверяемый файл
     * @param normalizedPath нормализованный путь к файлу с прямыми слэшами
     * @return причина пропуска {@link PreparedDiff.SkipReason} или {@link Optional#empty()}, если файл подлежит ревью
     */
    private static Optional<PreparedDiff.SkipReason> classifyFileSkipReason(PullRequestFile file, String normalizedPath) {
        return CLASSIFICATION_RULES.stream()
                .filter(rule -> rule.matcher().test(file, normalizedPath))
                .map(FileClassificationRule::reason)
                .findFirst();
    }

    /**
     * Проверяет, имеет ли файл статус удалённого ({@code status == "removed"}).
     *
     * @param file файл из PR
     * @return {@code true}, если файл был удалён
     */
    private static boolean isRemoved(PullRequestFile file) {
        return "removed".equalsIgnoreCase(file.status());
    }

    /**
     * Проверяет, является ли файл бинарным или не имеющим текстового unified diff патча.
     *
     * @param file файл из PR
     * @return {@code true}, если патч равен {@code null} или пуст
     */
    private static boolean isBinaryOrEmptyPatch(PullRequestFile file) {
        return file.patch() == null || file.patch().isBlank();
    }

    /**
     * Нормализует путь к файлу (заменяет обратные слэши Windows на прямые и обрезает пробелы).
     *
     * @param filename исходное имя файла
     * @return нормализованный путь
     */
    private static String normalizePath(String filename) {
        return filename == null ? "" : filename.replace('\\', '/').trim();
    }

    /**
     * Проверяет, относится ли путь файла к артефактам сборки/IDE, которые должны быть в {@code .gitignore} (FT-03).
     *
     * @param normalizedPath нормализованный путь к файлу
     * @return {@code true}, если файл является «шумом» для {@code .gitignore}
     */
    private static boolean isGitignoreNoise(String normalizedPath) {
        String lower = normalizedPath.toLowerCase(Locale.ROOT);
        return GITIGNORE_NOISE_RULES.stream().anyMatch(rule -> rule.test(lower));
    }

    /**
     * Проверяет, является ли файл служебным lock-файлом менеджера зависимостей или минифицированным ассетом (FT-04).
     *
     * @param normalizedPath нормализованный путь к файлу
     * @return {@code true}, если это lock-файл или минифицированный бандл
     */
    private static boolean isLockFile(String normalizedPath) {
        String lower = normalizedPath.toLowerCase(Locale.ROOT);
        int lastSlash = lower.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? lower.substring(lastSlash + 1) : lower;
        return LOCK_FILE_NAMES.contains(baseName)
                || baseName.endsWith(".lock")
                || baseName.endsWith(".min.js")
                || baseName.endsWith(".min.css");
    }

    /**
     * Проверяет, является ли файл автоматически сгенерированным маппером ({@code *MapperImpl.java})
     * или содержит аннотацию {@code @Generated} (FT-04).
     *
     * @param normalizedPath нормализованный путь к файлу
     * @param patch          текст патча файла
     * @return {@code true}, если файл сгенерирован автоматически
     */
    private static boolean isGeneratedCode(String normalizedPath, String patch) {
        return normalizedPath.endsWith("MapperImpl.java")
                || GENERATED_CODE_PATTERN.matcher(patch).find();
    }

    /**
     * Проверяет, является ли файл простым {@code POJO / DTO / Request / Response} без бизнес-логики и без аннотаций,
     * влияющих на поведение, валидацию, сериализацию или работу с БД (FT-04).
     * Анализ проводится только по добавленным в PR строкам ({@code +}), исключая удалённые ({@code -}) и контекстные строки.
     *
     * @param normalizedPath нормализованный путь к файлу
     * @param patch          текст патча файла
     * @return {@code true}, если это тривиальный DTO/POJO, который нужно пропустить
     */
    private static boolean isTrivialDtoOrPojo(String normalizedPath, String patch) {
        if (!DTO_OR_POJO_FILENAME_PATTERN.matcher(normalizedPath).matches()) {
            return false;
        }
        String addedCodeOnly = extractAddedLines(patch);
        if (LOGIC_EXPANDING_ANNOTATION_PATTERN.matcher(addedCodeOnly).find()) {
            return false;
        }
        return !BUSINESS_LOGIC_CONTROL_FLOW_PATTERN.matcher(addedCodeOnly).find();
    }

    /**
     * Извлекает из unified diff патча только добавленные строки кода (начинающиеся с {@code '+'}, кроме заголовка {@code '+++'}),
     * чтобы не реагировать на удалённые ({@code '-'}) и неизменённые контекстные строки.
     *
     * @param patch исходный unified diff патч
     * @return текст только добавленных строк
     */
    private static String extractAddedLines(String patch) {
        if (patch == null || patch.isEmpty()) {
            return "";
        }
        return patch.lines()
                .filter(line -> line.startsWith("+") && !line.startsWith("+++"))
                .reduce((a, b) -> a + "\n" + b)
                .orElse("");
    }

    /**
     * Создаёт локальное замечание ({@link ReviewResult.Finding}) уровня {@code MAJOR / MAINTAINABILITY}
     * для файла-артефакта, который должен быть добавлен в {@code .gitignore} (FT-03).
     *
     * @param filename путь к мусорному файлу
     * @return сформированное замечание {@link ReviewResult.Finding}
     */
    private static ReviewResult.Finding createGitignoreFinding(String filename) {
        return new ReviewResult.Finding(
                ReviewResult.Severity.MAJOR,
                ReviewResult.Category.MAINTAINABILITY,
                filename,
                null,
                "В PR попал артефакт сборки / IDE («шум»)",
                "Файл `" + filename + "` является сгенерированным артефактом или временным файлом и не должен храниться в Git.",
                "Удалите `" + filename + "` из индекса Git (`git rm --cached`) и добавьте соответствующее правило в `.gitignore`."
        );
    }

    /**
     * Создаёт локальное замечание ({@link ReviewResult.Finding}) уровня {@code MINOR / MAINTAINABILITY}
     * при превышении рекомендуемого количества файлов в коротком атомарном PR (FT-05).
     *
     * @param maxFiles максимальное количество файлов по конфигурации
     * @return сформированное замечание {@link ReviewResult.Finding}
     */
    private static ReviewResult.Finding createOversizedPrFinding(int maxFiles) {
        return new ReviewResult.Finding(
                ReviewResult.Severity.MINOR,
                ReviewResult.Category.MAINTAINABILITY,
                "PR_SIZE",
                null,
                "Превышен рекомендуемый размер Pull Request (> " + maxFiles + " файлов)",
                "Pull Request содержит слишком много файлов с логикой. Были проверены только первые " + maxFiles + " файлов.",
                "Разделите изменения на более короткие и атомарные PR, каждый из которых закрывает одну конкретную задачу."
        );
    }

    /**
     * Декларативное правило классификации файла: предикат проверки и соответствующая причина пропуска.
     *
     * @param matcher би-предикат, принимающий {@link PullRequestFile} и нормализованный путь
     * @param reason  причина пропуска при срабатывании предиката
     */
    private record FileClassificationRule(
            BiPredicate<PullRequestFile, String> matcher,
            PreparedDiff.SkipReason reason
    ) {
    }

    /**
     * Внутренний аккумулятор состояния при обходе файлов диффа.
     */
    private static final class DiffAccumulator {
        private final Config config;
        private final List<PreparedDiff.PreparedFile> includedFiles = new ArrayList<>();
        private final List<PreparedDiff.SkippedFile> skippedFiles = new ArrayList<>();
        private final List<ReviewResult.Finding> localFindings = new ArrayList<>();
        private boolean truncated = false;
        private int totalChars = 0;
        private int redactedSecretsCount = 0;
        private boolean oversizedPrFindingAdded = false;

        /**
         * Создаёт аккумулятор для заданной конфигурации лимитов.
         *
         * @param config конфигурация запуска
         */
        private DiffAccumulator(Config config) {
            this.config = config;
        }

        /**
         * Регистрирует пропущенный по правилам фильтрации файл и, если это {@code .gitignore}-шум,
         * добавляет локальное замечание в список {@code localFindings}.
         *
         * @param filename имя пропущенного файла
         * @param reason   причина пропуска
         */
        private void recordSkippedFile(String filename, PreparedDiff.SkipReason reason) {
            skippedFiles.add(new PreparedDiff.SkippedFile(filename, reason));
            if (reason == PreparedDiff.SkipReason.GITIGNORE_NOISE) {
                localFindings.add(createGitignoreFinding(filename));
            }
        }

        /**
         * Проверяет, не исчерпан ли бюджет по количеству файлов ({@code maxFiles})
         * или общему числу символов диффа ({@code maxTotalDiffChars}).
         *
         * @return причина пропуска по бюджету или {@link Optional#empty()}, если бюджет ещё доступен
         */
        private Optional<PreparedDiff.SkipReason> checkBudgetSkipReason() {
            if (includedFiles.size() >= config.maxFiles()) {
                return Optional.of(PreparedDiff.SkipReason.MAX_FILES_BUDGET_EXCEEDED);
            }
            if (totalChars >= config.maxTotalDiffChars()) {
                return Optional.of(PreparedDiff.SkipReason.TOTAL_CHARS_BUDGET_EXCEEDED);
            }
            return Optional.empty();
        }

        /**
         * Регистрирует пропуск файла из-за превышения бюджета лимитов и однократно формирует
         * замечание о слишком большом PR при превышении {@code maxFiles}.
         *
         * @param filename имя файла
         * @param reason   причина превышения бюджета
         */
        private void recordBudgetExceeded(String filename, PreparedDiff.SkipReason reason) {
            skippedFiles.add(new PreparedDiff.SkippedFile(filename, reason));
            truncated = true;
            if (reason == PreparedDiff.SkipReason.MAX_FILES_BUDGET_EXCEEDED && !oversizedPrFindingAdded) {
                localFindings.add(createOversizedPrFinding(config.maxFiles()));
                oversizedPrFindingAdded = true;
            }
        }

        /**
         * Применяет лимит длины патча к уже замаскированному тексту файла и добавляет его в {@code includedFiles}.
         *
         * @param file            исходный файл PR
         * @param redactionResult результат маскирования секретов в патче файла
         */
        private void includeSanitizedFile(PullRequestFile file, SecretRedactor.RedactionResult redactionResult) {
            int remainingTotalBudget = config.maxTotalDiffChars() - totalChars;
            int effectiveMaxChars = Math.min(config.maxPatchCharsPerFile(), remainingTotalBudget);
            if (effectiveMaxChars <= 0) {
                recordBudgetExceeded(file.filename(), PreparedDiff.SkipReason.TOTAL_CHARS_BUDGET_EXCEEDED);
                return;
            }

            redactedSecretsCount += redactionResult.redactedCount();
            String sanitizedPatch = redactionResult.sanitizedText();
            boolean fileTruncated = false;

            if (sanitizedPatch.length() > effectiveMaxChars) {
                sanitizedPatch = sanitizedPatch.substring(0, effectiveMaxChars) + TRUNCATED_SUFFIX;
                fileTruncated = true;
                truncated = true;
            }

            includedFiles.add(new PreparedDiff.PreparedFile(
                    file.filename(),
                    file.status(),
                    file.additions(),
                    file.deletions(),
                    sanitizedPatch,
                    fileTruncated
            ));
            totalChars += sanitizedPatch.length();
        }

        /**
         * Собирает финальный иммутабельный результат {@link PreparedDiff}.
         *
         * @return подготовленный дифф {@link PreparedDiff}
         */
        private PreparedDiff toPreparedDiff() {
            return new PreparedDiff(
                    List.copyOf(includedFiles),
                    List.copyOf(skippedFiles),
                    List.copyOf(localFindings),
                    truncated,
                    totalChars,
                    redactedSecretsCount
            );
        }
    }
}
