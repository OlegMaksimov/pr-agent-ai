# AI_LOG.md — Журнал разработки PR Review Agent

## Gate 1 — Архитектурный вижен
- **Активная роль:** Solution Architect
- **Вводные и решения человека:**
  - Запуск процесса по протоколу из `AGENTS.md` на базе `Тех. задание.md` («привет» → «давай»).
  - Утверждение архитектурного вижена, стека и диаграмм («ok», «сохрани файлы и сделай коммит по 1 шагу. потом приступим ко 2-му», «нет по 1 шагу сохрани также диаграммы в файл»).
- **Что сделал агент:**
  1. Проанализировал бизнес-ограничения из `Тех. задание.md` (1 час на MVP, немедленная польза на потоке входящих PR от coding-агентов).
  2. Сравнил 3 архитектурных варианта (GitHub Action + Stateless CLI vs Standalone Webhook-сервис vs GitHub App) по критериям инфраструктуры, Time-to-Value, безопасности, стоимости поддержки и локальной отладки. Обосновал выбор Stateless CLI + GitHub Actions с гексагональной архитектурой ядра.
  3. Определил целевой стек: Java 24, Gradle 8.14 (Kotlin DSL), стандартный `HttpClient` + `jackson-databind`, тесты на JUnit 5 + AssertJ.
  4. Спроектировал и отрисовал в Mermaid (зафиксировано в `README.md` и `AI_LOG.md`):
     - Контекстную диаграмму (C4 System Context);
     - Компонентную диаграмма (Hexagonal Architecture / Ports & Adapters).
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «4.2. Компонентная диаграмма (Hexagonal Architecture / Ports & Adapters) не отразилась, вижу только код».
  - *Правка 1:* Исправлен синтаксис Mermaid в диаграмме 4.2 — стрелки реализации `<|..` из `classDiagram` и угловые скобки `<<interface>>` заменены на валидный синтаксис `flowchart` (`-. "implements" .->` и узлы-стадионы `(["Interface: ..."])`). Диаграмма успешно отрендерилась.
  - *Замечание 2:* «нет по 1 шагу сохрани также диаграммы в файл».
  - *Правка 2:* Обе Mermaid-диаграммы (C4 Context и Hexagonal Components) добавлены непосредственно в `AI_LOG.md` (помимо `README.md`).
- **Верификация:**
  - Документация и Mermaid-диаграммы проверены человеком, сохранены в `README.md` и `AI_LOG.md`.

### Диаграммы Gate 1

#### 1. Контекстная диаграмма (C4 System Context)

```mermaid
flowchart TB
    Contributor(["👤 Контрибьютор<br/>(автор PR / coding-агент)"])
    Reviewer(["👤 Роман<br/>(Tech Lead / Reviewer)"])

    subgraph GitHub ["GitHub Platform"]
        PR["📦 GitHub Pull Request<br/>(Diff, Files, Comments)"]
        Actions["⚙️ GitHub Actions Runner<br/>(Триггер: pull_request / review_requested)"]
    end

    Agent["🤖 PR Review AI Agent<br/>(Java 24 Stateless CLI)"]
    LLM["🧠 OpenAI-Compatible LLM API<br/>(OpenAI / OpenRouter / DeepSeek / Ollama)"]

    Contributor -->|"1. Создаёт / обновляет PR<br/>или назначает ревьюера"| PR
    PR -->|"2. Событие запускает workflow"| Actions
    Actions -->|"3. Запускает fat-jar с контекстом PR"| Agent
    Agent -->|"4. Читает метаданные PR, список файлов и комментарии (REST API)"| PR
    Agent -->|"5. Отправляет очищенный и замаскированный diff (HTTPS)"| LLM
    LLM -->|"6. Возвращает структурированное ревью (JSON)"| Agent
    Agent -->|"7. Создаёт или обновляет (Upsert) Markdown-комментарий"| PR
    PR -->|"8. Читает готовое AI-ревью перед ручной проверкой"| Reviewer
```

#### 2. Компонентная диаграмма (Hexagonal Architecture / Ports & Adapters)

```mermaid
flowchart LR
    subgraph Driving ["Driving Adapter (Вход)"]
        CLI["Main (CLI & Env Parser)<br/>--dry-run | GitHub Action Env"]
    end

    subgraph Core ["Domain Core (Ядро приложения — чистая Java 24)"]
        Config["Config<br/>(Лимиты, флаги, настройки)"]
        Orchestrator["ReviewService<br/>(Оркестратор пайплайна & Fail-Open)"]

        subgraph Pipeline ["Diff & Prompt Pipeline"]
            Filter["DiffPreparer<br/>(Фильтрация шума & бюджет лимитов)"]
            Redactor["SecretRedactor<br/>(Маскирование секретов по правилам)"]
            Prompt["PromptBuilder<br/>(System + User Prompt)"]
        end

        subgraph OutputProcessing ["Response Processing"]
            Parser["ReviewParser<br/>(Устойчивый парсинг JSON из ответа LLM)"]
            Formatter["CommentFormatter<br/>(Markdown + идемпотентный HTML-маркер)"]
        end

        GitHubPort(["Interface: GitHubApi Port"])
        LlmPort(["Interface: LlmClient Port"])
    end

    subgraph Driven ["Driven Adapters (Инфраструктура)"]
        HttpGH["HttpGitHubApi<br/>(JDK HttpClient + Jackson)"]
        HttpLLM["OpenAiCompatibleLlmClient<br/>(JDK HttpClient + Retry 429/5xx)"]
        StubLLM["StubLlmClient<br/>(Офлайн-стратегия для --dry-run)"]
        FakeAdapters["In-Memory Fakes<br/>(Для Unit/TDD тестов)"]
    end

    CLI --> Config
    CLI --> Orchestrator

    Orchestrator --> GitHubPort
    Orchestrator --> Filter
    Filter --> Redactor
    Redactor --> Prompt
    Orchestrator --> LlmPort
    Orchestrator --> Parser
    Parser --> Formatter

    HttpGH -. "implements" .-> GitHubPort
    FakeAdapters -. "implements" .-> GitHubPort
    HttpLLM -. "implements" .-> LlmPort
    StubLLM -. "implements" .-> LlmPort
    FakeAdapters -. "implements" .-> LlmPort
```

---

## Gate 2 — Системный анализ и Контракты
- **Активная роль:** Системный аналитик
- **Вводные и решения человека:**
  - Проходить шаг за шагом, а не всё сразу («нет давай шаг за шагом, а не все сразу», «давай отдельно ФТ НФТ Out Of Scoupe»).
  - Ответы на 5 уточняющих вопросов (Шаг 2.1):
    1. «1 - пропускаем черновые PR»
    2. «2-файлы, которые должны быть игнорированы обычно должны быть прописаны в .gitignore. Если есть подозрение на "шум" выдавать как замечание»
    3. «3-PR должны быть короткими и содержать только те файлы, которые закрывают задачу. Твою рекомендацию принимаю, так же можно поставить фильтры на файлы которые не содержат логику( POJO, DTO, сгенерированные мапперы), если только они не используют различные анатации, которые расширяют логику.»
    4. «4 публикуем один сводный комментарий в PR»
    5. «5 Fail-Open»
  - Сохранить артефакты архитектуры и требований в отдельную папку («сохрани все файлы с шага 2.1-2.3 в отдельную папку с требованиями и архитектурой. потом спроси меня готовность перехода к следующему шагу»).
- **Что сделал агент:**
  1. Детализировал и согласовал по отдельности:
     - Функциональные требования (`FT-01..FT-08`), включая иерархию конфигурации (`ConfigMap/File -> Vault Secrets -> Env -> CLI`), детекцию `.gitignore`-шума как замечаний, умную фильтрацию тривиальных `POJO/DTO` (с исключением для файлов, содержащих аннотации валидации/сериализации/JPA/транзакций) и контроль размера короткого PR;
     - Нефункциональные требования (`NFT-01..NFT-06`): маскирование секретов, запрет исполнения кода из PR, Fail-Open + Retry, таймауты, идемпотентность и SOLID;
     - `Out of Scope` (включая разграничение промышленного SAST/SCA/DAST/AppSec-конвейера и легковесного AppSec-анализа диффа).
  2. Отрисовал и согласовал в Mermaid:
     - Блок-схему алгоритма работы (Flowchart);
     - Диаграмму последовательности (UML Sequence Diagram).
  3. Сохранил документацию и диаграммы в папку `docs/`:
     - `docs/01-architecture-vision.md`
     - `docs/02-system-requirements.md`
     - `docs/03-flows-and-sequences.md`
  4. Настроил сборку Gradle 8.14 (Kotlin DSL) на Java 24 (`build.gradle.kts`, `settings.gradle.kts`, Gradle Wrapper) и создал контракты в коде с полным покрытием Javadoc:
     - Порты: `GitHubApi`, `LlmClient`;
     - Доменные `record`-модели: `Config` (дефолтная модель `claude-haiku-5-5`, альтернативный пресет `gemini-4-argon`), `PullRequestInfo`, `PullRequestFile`, `IssueComment`, `PreparedDiff`, `Prompt`, `ReviewResult`, `RunReport`;
     - Каркасы сервисов с `UnsupportedOperationException("TODO: Gate 4")`: `SecretRedactor`, `DiffPreparer`, `PromptBuilder`, `ReviewParser`, `CommentFormatter`, `ReviewService`, `Main`.
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «по 1 пункту еще можно что-то наподобие config-map/файла конфигурации/vault».
  - *Правка 1:* В `FT-01` и контракт `Config` добавлена многоуровневая загрузка конфигурации (`Defaults -> ConfigMap/File (--config) -> Vault Secrets (--secrets-file) -> Env -> CLI`).
  - *Замечание 2:* «добавь еще анализ ИБ SAST и AppSec» (на этапе согласования Out of Scope).
  - *Правка 2:* В `Out of Scope` добавлен пункт о промышленных SAST/SCA/DAST и специализированных AppSec-сканерах с пояснением, что в MVP v1 выполняется легковесный AppSec-ревью диффа силами LLM (категория `SECURITY`) + маскирование секретов `SecretRedactor`.
  - *Замечание 3:* «добавь java-doc, комментарии описание к полям и методам».
  - *Правка 3:* Во все 17 Java-файлов добавлены подробные Javadoc-комментарии на русском языке (описание классов, `@param` для всех полей `record` и методов, `@return`, описание всех значений `enum`), настроена кодировка `UTF-8` для задачи `javadoc`.
  - *Замечание 4:* «почему Модель LLM по умолчанию = "gpt-4o-mini"?» → «Gemini 4 Argon или Claude Haiku почему нет?» → «claude-haiku-5-5 она дешеале».
  - *Правка 4:* Модель по умолчанию в `Config.DEFAULT_LLM_MODEL` заменена на `"claude-haiku-5-5"`, также добавлена константа `MODEL_GEMINI_4_ARGON = "gemini-4-argon"`.
- **Верификация:**
  - Выполнена команда `./gradlew testClasses javadoc` на JDK 24 (`openjdk-24.0.1`) — сборка и генерация Javadoc завершились со статусом `BUILD SUCCESSFUL` (0 ошибок, 0 предупреждений).

---

## Gate 3 — TDD: Тест-дизайн и падающие тесты [RED]
- **Активная роль:** QA Engineer
- **Вводные и решения человека:**
  - Проверить полноту покрытия всех ФТ/НФТ и вывести полную тест-модель («вроде все требования покрыли, перепроверь еще раз и выведи тест-модель»).
  - Утверждение тест-модели из 28 тест-кейсов (`TC-01..TC-28`) и переход к написанию тестов («ok», «да»).
  - Замечания на код-ревью тестов и In-Memory Fake адаптеров (см. ниже), после исправления которых получено подтверждение («ok»).
- **Что сделал агент:**
  1. Сформировал полную Тест-модель с матрицей трассировки ко всем требованиям (`FT-01..FT-08`, `NFT-01..NFT-06`) и сохранил её в `docs/04-test-model.md`.
  2. Реализовал потокобезопасные In-Memory Fake адаптеры портов (`FakeGitHubApi`, `FakeLlmClient`) и фабрику тестовых фикстур `TestFixtures` (паттерн Object Mother).
  3. Написал 7 тестовых классов на JUnit 5 + AssertJ с активным использованием `@ParameterizedTest` (`@MethodSource`, `@ValueSource`):
     - `ConfigTest` (`TC-01..TC-04`)
     - `SecretRedactorTest` (`TC-05..TC-08`)
     - `DiffPreparerTest` (`TC-09..TC-14`)
     - `PromptBuilderTest` (`TC-15`)
     - `ReviewParserTest` (`TC-16..TC-18`)
     - `CommentFormatterTest` (`TC-19`)
     - `ReviewServiceTest` (`TC-20..TC-28`)
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «1) почему ты не используешь параметрезированные тесты? 2) FakeGitHubApi в каждом методе проверяешь if (failureToThrow != null) { throw failureToThrow; } Этот будет работать под многопоточкой? есть непотокобезопасные счетки private int createCommentCallCount = 0; private int updateCommentCallCount = 0; createCommentCallCount++; 3) FakeLlmClient те же вопросы» + «if (failureToThrow != null) так и не объяснил».
  - *Правка 1:* Объяснена проблема видимости памяти (JMM) и гонки Check-Then-Act (TOCTOU) при двойном чтении не-`volatile` поля `failureToThrow` (риск `NullPointerException` при параллельном сбросе). Оба фейка (`FakeGitHubApi`, `FakeLlmClient`) переведены на `AtomicInteger`, `CopyOnWriteArrayList` и `AtomicReference<Supplier<? extends RuntimeException>>` с атомарным чтением в локальную переменную в едином методе `throwIfFailureConfigured()`. Однотипные проверки в `ConfigTest`, `SecretRedactorTest`, `DiffPreparerTest` переведены на `@ParameterizedTest`.
  - *Замечание 2:* «shouldApplyConfigurationHierarchyFromConfigMapVaultEnvAndCli попробуй сделать тоже параметрезированным или раздели на несколько методов, слишком большой класс. FakeGitHubApi#clearFailure() - не используется. общее замечание по тестам - у тебя в теле теста накидано и генерация данных и проверка. сделай рефакторинг, пусть тесты читаются легче, пусть всякая подготовка будет вне метода описана».
  - *Правка 2:* Создан класс `TestFixtures` (`src/test/java/dev/pragent/fixture/TestFixtures.java`), куда вынесена вся генерация входных моделей, файлов, патчей и JSON-ответов. Метод `shouldApplyConfigurationHierarchyFromConfigMapVaultEnvAndCli` переведён на `@ParameterizedTest` по уровням иерархии (`ConfigMap`, `Vault`, `Env`, `CLI`). Неиспользуемый метод `FakeGitHubApi#clearFailure()` удалён. Тела тестовых методов сокращены до лаконичных 2–6 строк (`Act` + `Assert`).
- **Верификация:**
  - Запущен `./gradlew test --continue` на JDK 24: все тесты компилируются, выполнено **57 тестовых прогонов (`57 tests completed, 57 failed`)** — честная фаза **TDD RED** (падение строго на заглушках `UnsupportedOperationException("TODO: Gate 4")`).

---

## Gate 4 — TDD: Реализация ядра до зелёных тестов [GREEN & REFACTOR]
- **Активная роль:** Senior Java Engineer
- **Вводные и решения человека:**
  - Разрешение на переход к реализации доменного ядра («давай»).
  - Замечания на код-ревью по декомпозиции `DiffPreparer#prepare` и покрытию приватных методов Javadoc-комментариями (см. ниже), после исправления которых получено подтверждение («ok»).
- **Что сделал агент:**
  1. Реализовал все 7 классов доменного ядра для перевода 57 тестов из фазы RED в фазу **GREEN**:
     - `Config` — загрузка и валидация конфигурации из иерархии `Defaults -> ConfigMap/File (--config) -> Vault Secrets (--secrets-file) -> Env -> CLI`.
     - `SecretRedactor` — декларативный список правил маскирования PEM-ключей, токенов GitHub/OpenAI/AWS, заголовков `Bearer` и присваиваний `password/secret/api_key/vault_token` с поддержкой кастомных правил (Open/Closed).
     - `DiffPreparer` — декларативная классификация файлов (`CLASSIFICATION_RULES`), генерация локальных замечаний `MAJOR / MAINTAINABILITY` на `.gitignore`-шум (`build/`, `target/`, `dist/`, `node_modules/`, `.idea/`, `*.jar`, `*.class`, `*.log`), фильтрация удалённых/бинарных/lock-файлов, `@Generated`-мапперов и тривиальных `DTO/POJO` (с сохранением `DTO/POJO`, содержащих логические аннотации `@Valid`, `@NotNull`, `@JsonProperty`, `@Entity`, `@Transactional`), контроль бюджетов (`maxFiles`, `maxPatchCharsPerFile`, `maxTotalDiffChars`).
     - `PromptBuilder` — сборка `System Prompt` (роль Senior Backend & AppSec Engineer, строгая JSON-схема) и `User Prompt`.
     - `ReviewParser` — устойчивое извлечение JSON из обёрток ```` ```json ```` и текста, слияние с локальными замечаниями (`parseAndMerge`, `fromLocalFindingsOnly`) и эскалация вердикта до `REQUEST_CHANGES` при наличии `CRITICAL`/`MAJOR` проблем.
     - `CommentFormatter` — генерация единого сводного Markdown-отчёта со скрытым маркером `<!-- ai-pr-review-agent -->`, сортировкой замечаний по критичности и блоком статистики `<details>`.
     - `ReviewService` — полная оркестрация пайплайна, идемпотентный Upsert комментария (`POST`/`PATCH`), поддержка `--dry-run` и политики **Fail-Open** (`RunStatus.FAILED`).
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «DiffPreparer#prepare метод слишком большой. Давай вынесем проверки в цикле ( напр 110-113 строчки) в отдельные приватные методы».
  - *Правка 1:* Проведён рефакторинг `DiffPreparer`: цепочка проверок вынесена в декларативный список `CLASSIFICATION_RULES` (`FileClassificationRule`) и метод `classifyFileSkipReason`, состояние обхода инкапсулировано во внутренний класс `DiffAccumulator`, а сам метод `prepare` сокращён до 8 строк с вызовом `processSingleFile`.
  - *Замечание 2:* «добавь jvadoc для приватных метод во всех классах».
  - *Правка 2:* Добавлены подробные Javadoc-комментарии ко всем приватным методам и внутренним классам/записям в `Config`, `DiffPreparer`, `ReviewParser`, `CommentFormatter` и `ReviewService`.
- **Верификация:**
  - Запущен `./gradlew test javadoc` на JDK 24: **57 из 57 тестов прошли успешно (`BUILD SUCCESSFUL`, фаза GREEN)**, генерация Javadoc выполнена без ошибок и предупреждений.

---

## Gate 5 — Инфраструктурные адаптеры, CLI и упаковка
- **Активная роль:** Senior Java Engineer
- **Вводные и решения человека:**
  - Разрешение на переход к реализации инфраструктурного слоя («давай»).
  - Замечания на код-ревью по использованию Stream API и балансу читаемости (см. ниже), после исправления которых получено подтверждение («ok»).
- **Что сделал агент:**
  1. Реализовал HTTP-адаптеры на стандартном `java.net.http.HttpClient` JDK 24 и офлайн-стратегию:
     - `HttpGitHubApi` (`dev.pragent.adapter.github`) — клиент к GitHub REST API v3 с таймаутами `10s / 30s` (`NFT-04`).
     - `OpenAiCompatibleLlmClient` (`dev.pragent.adapter.llm`) — клиент к `/v1/chat/completions` с автоматическим Retry (до 2 повторов с паузой) на `HTTP 429, 500, 502, 503, 504` (`NFT-03`) и таймаутом `60s` (`NFT-04`).
     - `StubLlmClient` (`dev.pragent.adapter.llm`) — декларативный эвристический анализатор (`HEURISTIC_RULES`) для режима `--dry-run` без внешнего ключа LLM.
     - `Main` (`dev.pragent`) — входной CLI-адаптер с выбором стратегии `LlmClient`, поддержкой сохранения Markdown-отчёта в `--output` файл и соблюдением политики `Fail-Open`.
  2. Написал интеграционные тесты на встроенном `com.sun.net.httpserver.HttpServer`:
     - `HttpGitHubApiTest`
     - `LlmAdaptersTest` (проверка Retry `429 -> 503 -> 200`, исчерпания попыток и `StubLlmClient`)
     - `MainCliTest` (сквозной запуск CLI в `--dry-run` с генерацией файла отчёта и проверка кодов возврата).
  3. Собрал исполняемый архив `build/libs/pr-review-agent-1.0.0-all.jar` (`./gradlew fatJar`).
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «просмотрел, давай перепишем весь код с использованием StreamApi».
  - *Правка 1:* Агрегация, фильтрация и трансформация коллекций в `Config`, `SecretRedactor`, `DiffPreparer`, `PromptBuilder`, `ReviewParser`, `CommentFormatter`, `HttpGitHubApi`, `StubLlmClient` переведены на Java Stream API (`Stream.reduce`, `Collectors.joining`, `Stream.concat`, `StreamSupport.stream`, `anyMatch`, `findFirst`).
  - *Замечание 2:* «Config#parseCliArgs, Config#extractCliEntry, DiffPreparer#processSingleFile, ReviewParser#parse усложнил чтение, можно вернуть обратно к for или перепиши».
  - *Правка 2:* В соответствии с принципом KISS в `Config#parseCliArgs`, `DiffPreparer#processSingleFile` и `ReviewParser#parse` (и `parseEnum`) возвращены линейные и легко читаемые конструкции (`for` и плоские guard-clauses `if (..isPresent()) return;`), а Stream API оставлен там, где он делает код чище и декларативнее.
- **Верификация:**
  - Запущен `./gradlew test javadoc fatJar` на JDK 24: **65 из 65 тестов прошли успешно (`BUILD SUCCESSFUL`)**, `javadoc` без предупреждений, собран `build/libs/pr-review-agent-1.0.0-all.jar`.

---

## Gate 6 — E2E проверка (Dry-Run), CI/CD и финализация
- **Активная роль:** T-Shape Engineer
- **Вводные и решения человека:**
  - Подтверждение перехода к финальному гейту («да»).
- **Что сделал агент:**
  1. Запустил собранный `build/libs/pr-review-agent-1.0.0-all.jar` в режиме `--dry-run` на реальных публичных PR из GitHub (`junit-team/junit5#4000` и `octocat/Hello-World#6`) через реальный GitHub REST API (`https://api.github.com`) и сохранил сгенерированные Markdown-комментарии в `demo/dry-run-junit5-pr4000.md` и `demo/dry-run-review-sample.md`.
  2. Добавил файл конфигурации `config/pr-agent.properties` (шаблон ConfigMap) и GitHub Actions workflow `.github/workflows/ai-review.yml` с минимальными правами (`contents: read`, `pull-requests: write`).
  3. Финализировал `README.md` (инструкция быстрого старта, описание иерархии конфигурации ConfigMap/Vault/Env/CLI, ссылки на `docs/` и `demo/`) и `AI_LOG.md`.
- **Замечания человека на ревью и внесённые правки:**
  - *Замечание 1:* «config/pr-agent.properties поправь кодировку, не читаются русские символы».
  - *Правка 1:* В `config/pr-agent.properties` комментарии переведены на чистый ASCII (английский язык) для корректного отображения в IntelliJ IDEA (где `.properties` по умолчанию открываются в ISO-8859-1), а в `Config#loadPropertiesFile` чтение переведено на `Files.newBufferedReader(path, StandardCharsets.UTF_8)`.
  - *Замечание 2:* «напиши для меня боевую конфигурацию, которая будет использовать данные из моего тарифа opencode».
  - *Правка 2:* Проверен активный провайдер `opencode-go` и настроены `config/pr-agent.properties`, `Config.DEFAULT_LLM_API_URL` (`https://opencode.ai/zen/go/v1/chat/completions`), модель `claude-haiku-5-5` и шаблон секретов `config/vault-secrets.example.properties`.
  - *Замечание 3:* Боевой запуск на `https://github.com/OlegMaksimov/pr-review-sandbox/pull/1` выявил: 1) разбиение `-Dfile.encoding=UTF-8` в PowerShell без кавычек; 2) требование заголовка `x-opencode-session` шлюзом OpenCode Go (`HTTP 400 MissingSessionID`); 3) кодировку консоли Windows (`cp866`).
  - *Правка 3:* В `OpenAiCompatibleLlmClient` добавлена передача заголовка `x-opencode-session` (из `OPENCODE_SESSION_ID` или автогенерация `ses_<UUID>`), а в `Main` настроено автоопределение кодировки консоли `System.console().charset()`.
  - *Замечание 4:* «отлично. накидай в readme примеры запусков из cmd\PowerShell как ты мне предлагал».
  - *Правка 4:* В `README.md` добавлены готовые блоки команд запуска для **PowerShell** и **CMD**.
  - *Замечание 5:* «1) В блоке «Быстрый старт» сделать основной командой универсальный запуск (./gradlew test javadoc fatJar и java -jar build/libs/pr-review-agent-1.0.0-all.jar ...), а примеры с явным путём к java.exe для Windows PowerShell/CMD убрать под спойлер <details><summary>Примеры запуска на Windows (PowerShell / CMD)</summary>...</details> или заменить на универсальный $env:JAVA_HOME\bin\java.exe 2) В DiffPreparer#isTrivialDtoOrPojo (строка 235) регулярка LOGIC_EXPANDING_ANNOTATION_PATTERN ищет @NotNull, @Valid, @JsonProperty и т.д. по всему тексту patch (включая строки с -, то есть удалённые строки, и контекстные строки). Кроме того, под DTO_OR_POJO_FILENAME_PATTERN (*(Dto|Pojo|Vo|Record).java$) не попадают файлы *Request.java и *Response.java, хотя они упомянуты в описании FT-04 (docs/02-system-requirements.md, строка 24».
  - *Правка 5:*
    1) В `README.md` основными командами сделаны универсальные `./gradlew test javadoc fatJar` и `java -jar build/libs/pr-review-agent-1.0.0-all.jar ...`, а Windows-примеры для PowerShell/CMD убраны под спойлер `<details>` с использованием универсального `$env:JAVA_HOME\bin\java.exe` / `%JAVA_HOME%\bin\java.exe`.
    2) В `DiffPreparer` шаблон `DTO_OR_POJO_FILENAME_PATTERN` расширен до `(?i).*(Dto|Pojo|Vo|Record|Request|Response)\\.java$`, а в `isTrivialDtoOrPojo` добавлен метод `extractAddedLines(patch)`, который фильтрует только добавленные строки (`+`, исключая `+++`), чтобы не срабатывать на удалённые (`-`) и контекстные строки диффа. Добавлены параметризованные тесты в `DiffPreparerTest`.
- **Верификация:**
  - Боевой и E2E `--dry-run` запуски `java -jar build/libs/pr-review-agent-1.0.0-all.jar` успешно протестированы человеком на `OlegMaksimov/pr-review-sandbox#1`, а также на `junit-team/junit5#4000` и `octocat/Hello-World#6` (`DRY_RUN_SUCCESS`, exit code `0`).
  - Финальный прогон `./gradlew test javadoc fatJar` — **67 из 67 тестов `PASSED` (`BUILD SUCCESSFUL`)**.





