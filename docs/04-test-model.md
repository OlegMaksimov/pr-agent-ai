# Gate 3 — Тест-модель и Матрица трассировки требований (QA Engineer)

## 1. Сводная матрица покрытия требований (Traceability Matrix)

| ID Требования | Краткое содержание требования | Покрывающие тест-кейсы | Статус покрытия |
| :--- | :--- | :--- | :--- |
| **FT-01** | Многоуровневая конфигурация (`Defaults -> ConfigMap/File -> Vault Secrets -> Env -> CLI`) и валидация | `TC-01`, `TC-02`, `TC-04` | ✅ 100% |
| **FT-02** | Пропуск черновых PR (`isDraft == true` -> `SKIPPED`) | `TC-20` | ✅ 100% |
| **FT-03** | Детекция `.gitignore`-шума (`build/`, `target/`, `.idea/`, `*.jar`, `*.class`, `*.log`) как замечаний `MAJOR / MAINTAINABILITY` без отправки патча в LLM | `TC-09`, `TC-18`, `TC-22` | ✅ 100% |
| **FT-04** | Умная фильтрация (`removed`, бинарники, lock-файлы, `@Generated`, простые `POJO/DTO`) + **исключение** для `DTO/POJO` с логическими аннотациями (`@Valid`, `@NotNull`, `@JsonProperty`, `@Entity`, `@Transactional`) | `TC-10`, `TC-11`, `TC-12`, `TC-21` | ✅ 100% |
| **FT-05** | Бюджет лимитов (`maxFiles=20`, `maxPatchCharsPerFile=4000`, `maxTotalDiffChars=30000`), маркер `...[TRUNCATED]...` и замечание при `> 20` файлов | `TC-13`, `TC-14` | ✅ 100% |
| **FT-06** | Сборка `System Prompt` (роль Senior Backend & AppSec Reviewer, JSON-схема) и `User Prompt` | `TC-15` | ✅ 100% |
| **FT-07** | Устойчивый парсинг ответа LLM (чистый JSON, блок ```` ```json ````, текст вокруг `{...}`) и слияние с локальными замечаниями (`parseAndMerge`, `fromLocalFindingsOnly`) | `TC-16`, `TC-17`, `TC-18`, `TC-22` | ✅ 100% |
| **FT-08** | Форматирование единого комментария с маркером `<!-- ai-pr-review-agent -->`, публикация (`POST`/`PATCH`) и режим `--dry-run` | `TC-19`, `TC-23`, `TC-24`, `TC-26` | ✅ 100% |
| **NFT-01** | Маскирование секретов (PEM, GitHub/OpenAI/AWS токены, `Bearer`, `password/secret/api_key/vault_token`) в диффе, описании PR и `Config.toString()` | `TC-03`, `TC-05`, `TC-06`, `TC-07`, `TC-25` | ✅ 100% |
| **NFT-02** | Безопасность исполнения (работа только с текстовыми моделями диффа через порт `GitHubApi`, без клонирования и запуска кода) | Все тесты `DiffPreparerTest` и `ReviewServiceTest` | ✅ 100% |
| **NFT-03** | Отказоустойчивость Fail-Open при сбое LLM, невалидном JSON от LLM или ошибке GitHub API (`RunStatus.FAILED`) | `TC-27`, `TC-28` | ✅ 100% |
| **NFT-04** | Производительность и работа в памяти без внешних БД | Весь тестовый набор (`< 1 сек` в памяти) | ✅ 100% |
| **NFT-05** | Идемпотентность: повторный прогон обновляет (`PATCH`) существующий комментарий с маркером `<!-- ai-pr-review-agent -->`, не создавая дублей | `TC-19`, `TC-24` | ✅ 100% |
| **NFT-06** | Расширяемость (Open/Closed — кастомные правила без правки движка) и тестируемость ядра через In-Memory Fakes | `TC-08`, `FakeGitHubApi`, `FakeLlmClient` | ✅ 100% |

---

## 2. Структура тест-модели (Тестовые классы и In-Memory Fakes)

```mermaid
flowchart TB
    subgraph Fakes ["In-Memory Test Doubles (src/test/java/dev/pragent/fake)"]
        FakeGH["FakeGitHubApi<br/>(Хранит PR, файлы и список комментариев в памяти,<br/>считает вызовы POST / PATCH)"]
        FakeLLM["FakeLlmClient<br/>(Возвращает заданный JSON, запоминает последний Prompt<br/>или эмулирует сбой / битый ответ)"]
    end

    subgraph UnitTests ["Unit Tests — Изолированные компоненты ядра"]
        T1["ConfigTest<br/>(TC-01 .. TC-04)"]
        T2["SecretRedactorTest<br/>(TC-05 .. TC-08)"]
        T3["DiffPreparerTest<br/>(TC-09 .. TC-14)"]
        T4["PromptBuilderTest<br/>(TC-15)"]
        T5["ReviewParserTest<br/>(TC-16 .. TC-18)"]
        T6["CommentFormatterTest<br/>(TC-19)"]
    end

    subgraph ComponentTests ["Component / Pipeline Tests — Оркестрация ядра"]
        T7["ReviewServiceTest<br/>(TC-20 .. TC-28)"]
    end

    T7 --> FakeGH
    T7 --> FakeLLM
```

---

## 3. Каталог тест-кейсов (28 тестов)

| ID | Класс | Метод | Требование | Описание проверки |
| :--- | :--- | :--- | :--- | :--- |
| **TC-01** | `ConfigTest` | `shouldLoadDefaultValuesWhenOnlyRequiredParamsProvided` | FT-01 | Дефолты: `llmModel = "claude-haiku-5-5"`, лимиты `20 / 4000 / 30000`, `dryRun = false` |
| **TC-02** | `ConfigTest` | `shouldApplyConfigurationHierarchyFromConfigMapVaultEnvAndCli` | FT-01 | Приоритет: `Defaults -> ConfigMap (--config) -> Vault (--secrets-file) -> Env -> CLI` |
| **TC-03** | `ConfigTest` | `shouldRedactSecretsInToString` | NFT-01 | В `Config.toString()` токены `githubToken` и `llmApiKey` скрыты за `[REDACTED]` |
| **TC-04** | `ConfigTest` | `shouldThrowIllegalArgumentExceptionWhenRequiredRepoOrPrMissingOrInvalid` | FT-01 | Ошибка валидации при пустом `repo` или `prNumber <= 0` |
| **TC-05** | `SecretRedactorTest` | `shouldRedactPemPrivateKeyBlocks` | NFT-01 | Маскирование многострочных блоков `-----BEGIN ... PRIVATE KEY-----` |
| **TC-06** | `SecretRedactorTest` | `shouldRedactGitHubOpenAiAndAwsTokens` | NFT-01 | Маскирование `ghp_...`, `github_pat_...`, `sk-...`, `AKIA...` |
| **TC-07** | `SecretRedactorTest` | `shouldRedactBearerHeadersAndSecretAssignments` | NFT-01 | Маскирование `Bearer ...` и `password/secret/api_key/vault_token = "..."` |
| **TC-08** | `SecretRedactorTest` | `shouldSupportCustomDeclarativeRedactionRules` | NFT-06 | Добавление пользовательского правила `RedactionRule` (Open/Closed) |
| **TC-09** | `DiffPreparerTest` | `shouldDetectGitignoreNoiseAndCreateLocalFindingsWithoutSendingToLlm` | FT-03 | Артефакты `build/`, `target/`, `.idea/`, `*.jar`, `*.class`, `*.log` дают замечание `MAJOR` |
| **TC-10** | `DiffPreparerTest` | `shouldSkipRemovedBinaryAndLockFilesWithoutFindings` | FT-04 | Удалённые файлы, бинарники и lock-файлы пропускаются без замечаний |
| **TC-11** | `DiffPreparerTest` | `shouldSkipGeneratedMappersAndTrivialDtoWithoutLogicAnnotations` | FT-04 | Сгенерированные `*MapperImpl`/`@Generated` и простые `DTO/POJO` без логики пропускаются |
| **TC-12** | `DiffPreparerTest` | `shouldIncludeDtoAndPojoWhenTheyContainLogicExpandingAnnotations` | FT-04 | `DTO/POJO` с `@Valid`, `@NotNull`, `@Size`, `@JsonProperty`, `@Entity`, `@Transactional` отправляются в LLM |
| **TC-13** | `DiffPreparerTest` | `shouldEnforceMaxFilesLimitAndAddOversizedPrFinding` | FT-05 | При `> 20` файлов список обрезается до 20 и создаётся замечание о превышении размера PR |
| **TC-14** | `DiffPreparerTest` | `shouldTruncateOversizedFilePatchAndRespectTotalDiffCharsBudget` | FT-05 | Обрезка патча до `maxPatchCharsPerFile` с `...[TRUNCATED]...` и контроль `maxTotalDiffChars` |
| **TC-15** | `PromptBuilderTest` | `shouldBuildSystemAndUserPromptsWithAppSecInstructionsAndSanitizedDiffs` | FT-06 | Сборка System Prompt (JSON схема + AppSec) и User Prompt (метаданные + патчи) |
| **TC-16** | `ReviewParserTest` | `shouldParseCleanValidJsonFromLlm` | FT-07 | Десериализация чистого JSON от LLM в `ReviewResult` |
| **TC-17** | `ReviewParserTest` | `shouldExtractJsonFromMarkdownCodeFenceAndSurroundingText` | FT-07 | Извлечение JSON из обёртки ```` ```json ... ``` ```` и поясняющего текста |
| **TC-18** | `ReviewParserTest` | `shouldMergeLlmFindingsWithLocalFindingsAndEscalateVerdict` | FT-03, FT-05, FT-07 | Объединение замечаний LLM и локальных замечаний с повышением вердикта до `REQUEST_CHANGES` |
| **TC-19** | `CommentFormatterTest` | `shouldFormatSingleSummaryCommentWithIdempotentMarkerAndStatistics` | FT-08, NFT-05 | Форматирование единого комментария с маркером `<!-- ai-pr-review-agent -->` |
| **TC-20** | `ReviewServiceTest` | `shouldSkipDraftPullRequestWithoutCallingLlm` | FT-02 | Пропуск чернового PR (`isDraft == true` -> `SKIPPED`) |
| **TC-21** | `ReviewServiceTest` | `shouldSkipPullRequestWhenNoReviewableFilesAndNoLocalFindings` | FT-04 | Пропуск PR, где все файлы отфильтрованы и нет `.gitignore`-шума |
| **TC-22** | `ReviewServiceTest` | `shouldPublishReviewWithLocalFindingsWithoutCallingLlmWhenOnlyGitignoreNoisePresent` | FT-03, FT-07 | Публикация замечаний по `.gitignore`-шуму без вызова LLM |
| **TC-23** | `ReviewServiceTest` | `shouldCreateNewIssueCommentWhenNoExistingBotCommentFound` | FT-08 | Создание нового комментария (`POST`), когда комментария бота ещё нет |
| **TC-24** | `ReviewServiceTest` | `shouldUpdateExistingIssueCommentWhenMarkerFound` | FT-08, NFT-05 | Идемпотентное обновление (`PATCH`) существующего комментария с маркером |
| **TC-25** | `ReviewServiceTest` | `shouldRedactSecretsInPrBodyAndFilePatchesBeforeSendingToLlm` | NFT-01 | Сквозная проверка маскирования секретов и в описании PR, и в патчах файлов |
| **TC-26** | `ReviewServiceTest` | `shouldNotTouchGitHubCommentsInDryRunMode` | FT-08 | В режиме `--dry-run` статус `DRY_RUN_SUCCESS`, GitHub не модифицируется |
| **TC-27** | `ReviewServiceTest` | `shouldFailOpenWhenLlmThrowsExceptionOrReturnsCorruptedNonJson` | NFT-03 | Политика Fail-Open (`RunStatus.FAILED`) при падении или битом ответе LLM |
| **TC-28** | `ReviewServiceTest` | `shouldFailOpenWhenGitHubApiThrowsException` | NFT-03 | Политика Fail-Open (`RunStatus.FAILED`) при ошибке GitHub API |
