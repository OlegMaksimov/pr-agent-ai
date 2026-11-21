# Gate 2 (Шаг 2.3) — Блок-схема бизнес-логики и Диаграмма последовательности

## 1. Блок-схема алгоритма работы (Flowchart)

```mermaid
flowchart TD
    Start(["🚀 Старт агента (Main / ReviewService)"]) --> LoadCfg["Загрузка Config<br/>(Defaults -> ConfigMap/File -> Vault Secrets -> Env/CLI)"]
    LoadCfg --> FetchPR["GitHubApi.getPullRequest(repo, prNumber)"]

    FetchPR --> IsDraft{"PR в статусе Draft?"}
    IsDraft -- "Да" --> SkipDraft(["⏭️ Завершение: Status = SKIPPED<br/>(Черновой PR пропущен)"])

    IsDraft -- "Нет" --> FetchFiles["GitHubApi.getPullRequestFiles(repo, prNumber)"]
    FetchFiles --> ClassifyFiles["DiffPreparer: классификация каждого файла"]

    ClassifyFiles --> CheckGitignore{"Файл — шум для .gitignore?<br/>(build/, target/, .idea/, *.class, *.jar, *.log)"}
    CheckGitignore -- "Да" --> AddNoiseFinding["Исключить патч из LLM +<br/>Добавить локальное замечание (MAJOR / MAINTAINABILITY):<br/>«Убрать артефакт из PR и добавить в .gitignore»"]

    CheckGitignore -- "Нет" --> CheckTrivial{"Удалённый файл / lock-файл /<br/>@Generated маппер / простой POJO-DTO?"}
    CheckTrivial -- "Да, это POJO/DTO" --> HasLogicAnnotations{"Есть аннотации, расширяющие логику?<br/>(@Valid, @NotNull, @JsonProperty, @Entity, @Transactional...)"}
    HasLogicAnnotations -- "Нет (чистый DTO без логики)" --> SkipTrivial["Пропустить файл (экономия контекста)"]
    HasLogicAnnotations -- "Да" --> IncludeFile["Включить файл в список для LLM"]
    CheckTrivial -- "Да (lock / removed / @Generated)" --> SkipTrivial
    CheckTrivial -- "Нет (код с логикой)" --> IncludeFile

    AddNoiseFinding --> MergeLists["Сводка классификации файлов"]
    SkipTrivial --> MergeLists
    IncludeFile --> MergeLists

    MergeLists --> CheckBudget{"Превышен лимит файлов (> 20)<br/>или символов диффа (4k/30k)?"}
    CheckBudget -- "Да" --> Truncate["Обрезка до лимитов с ...[TRUNCATED]... +<br/>При > 20 файлов: добавить замечание<br/>«PR слишком большой, разбейте на атомарные задачи»"]
    CheckBudget -- "Нет" --> CheckHasLlmFiles
    Truncate --> CheckHasLlmFiles{"Есть файлы для отправки в LLM?"}

    CheckHasLlmFiles -- "Нет" --> HasLocalFindings{"Есть локальные замечания<br/>(по .gitignore-шуму)? "}
    HasLocalFindings -- "Нет" --> SkipEmpty(["⏭️ Завершение: Status = SKIPPED<br/>(Нет релевантных изменений для ревью)"])
    HasLocalFindings -- "Да" --> FormatMd

    CheckHasLlmFiles -- "Да" --> Redact["SecretRedactor: маскирование секретов<br/>(PEM, токены, Bearer, password/api_key) -> [REDACTED]"]
    Redact --> BuildPrompt["PromptBuilder: сборка System + User Prompt"]
    BuildPrompt --> CallLlm["LlmClient.generateReview(prompt)<br/>(с Retry на 429/5xx)"]

    CallLlm --> LlmOk{"Ответ получен и<br/>ReviewParser извлёк валидный JSON?"}
    LlmOk -- "Нет (Сбой LLM / битый JSON)" --> FailOpen(["⚠️ Fail-Open: логирование ошибки<br/>Завершение: Status = FAILED (exit code 0)"])

    LlmOk -- "Да" --> CombineFindings["Объединение замечаний LLM<br/>с локальными замечаниями (.gitignore-шум / размер PR)"]
    CombineFindings --> FormatMd["CommentFormatter: генерация единого Markdown-отчёта<br/>с маркером <!-- ai-pr-review-agent -->"]

    FormatMd --> IsDryRun{"Включён режим --dry-run?"}
    IsDryRun -- "Да" --> OutputLocal(["📝 Вывод Markdown локально<br/>Завершение: Status = DRY_RUN_SUCCESS"])

    IsDryRun -- "Нет" --> FindComment["GitHubApi.listIssueComments(repo, prNumber)<br/>Поиск маркера <!-- ai-pr-review-agent -->"]
    FindComment --> CommentExists{"Комментарий найден?"}
    CommentExists -- "Да" --> UpdateComment["GitHubApi.updateIssueComment(...) [PATCH]"]
    CommentExists -- "Нет" --> CreateComment["GitHubApi.createIssueComment(...) [POST]"]

    UpdateComment --> Done(["✅ Завершение: Status = PUBLISHED"])
    CreateComment --> Done
```

---

## 2. Диаграмма последовательности (UML Sequence Diagram)

```mermaid
sequenceDiagram
    autonumber
    actor GHAction as GitHub Action / CLI
    participant Main as Main
    participant Config as ConfigLoader
    participant Service as ReviewService
    participant GHPort as GitHubApi
    participant Diff as DiffPreparer
    participant Redactor as SecretRedactor
    participant Prompt as PromptBuilder
    participant LlmPort as LlmClient
    participant Parser as ReviewParser
    participant Formatter as CommentFormatter

    GHAction->>Main: Запуск jar (CLI args / Env / ConfigMap / Vault file)
    Main->>Config: load(args, env)
    Config-->>Main: Config
    Main->>Service: runReview(config)

    Service->>GHPort: getPullRequest(repo, prNumber)
    GHPort-->>Service: PullRequestInfo (title, body, isDraft, ...)

    alt isDraft == true
        Service-->>Main: RunReport(status = SKIPPED, reason = "Draft PR")
    else PR готов к ревью (isDraft == false)
        Service->>GHPort: getPullRequestFiles(repo, prNumber)
        GHPort-->>Service: List<PullRequestFile>

        Service->>Diff: prepare(files, config)
        Note over Diff: 1. Детекция .gitignore-шума -> localFindings<br/>2. Фильтрация lock / @Generated / простых DTO без аннотаций<br/>3. Проверка лимитов (20 файлов, 4k/30k символов)
        loop Для каждого включённого файла
            Diff->>Redactor: redact(patch)
            Redactor-->>Diff: sanitizedPatch ([REDACTED])
        end
        Diff-->>Service: PreparedDiff (includedFiles, skippedFiles, localFindings, truncated)

        alt includedFiles.isEmpty() && localFindings.isEmpty()
            Service-->>Main: RunReport(status = SKIPPED, reason = "No reviewable files")
        else Есть файлы для LLM или локальные замечания (.gitignore-шум)
            alt !includedFiles.isEmpty()
                Service->>Redactor: redact(prInfo.body())
                Redactor-->>Service: sanitizedBody
                Service->>Prompt: build(prInfo, sanitizedBody, preparedDiff)
                Prompt-->>Service: Prompt (systemPrompt, userPrompt)

                Service->>LlmPort: generateReview(prompt)
                alt Сбой LLM или невалидный JSON (Fail-Open)
                    LlmPort-->>Service: Exception / Invalid JSON
                    Service-->>Main: RunReport(status = FAILED, errorMessage)
                else Успешный ответ от LLM
                    LlmPort-->>Service: rawJsonResponse
                    Service->>Parser: parseAndMerge(rawJsonResponse, preparedDiff.localFindings())
                    Parser-->>Service: ReviewResult (summary, verdict, mergedFindings)
                end
            else Только локальные замечания (без вызова LLM)
                Service->>Parser: fromLocalFindingsOnly(preparedDiff.localFindings())
                Parser-->>Service: ReviewResult (REQUEST_CHANGES / COMMENT, localFindings)
            end

            opt ReviewResult успешно сформирован
                Service->>Formatter: format(prInfo, preparedDiff, reviewResult)
                Formatter-->>Service: markdownBody (с маркером <!-- ai-pr-review-agent -->)

                alt config.dryRun() == true
                    Service-->>Main: RunReport(status = DRY_RUN_SUCCESS, markdownBody)
                else Боевой режим (Idempotent Upsert в GitHub)
                    Service->>GHPort: listIssueComments(repo, prNumber)
                    GHPort-->>Service: List<IssueComment>
                    alt Найден комментарий с <!-- ai-pr-review-agent -->
                        Service->>GHPort: updateIssueComment(repo, existingCommentId, markdownBody)
                        GHPort-->>Service: Updated IssueComment
                    else Комментарий не найден
                        Service->>GHPort: createIssueComment(repo, prNumber, markdownBody)
                        GHPort-->>Service: Created IssueComment
                    end
                    Service-->>Main: RunReport(status = PUBLISHED, markdownBody)
                end
            end
        end
    end
    Main-->>GHAction: Вывод отчёта и завершение (exit code 0 при Fail-Open)
```
