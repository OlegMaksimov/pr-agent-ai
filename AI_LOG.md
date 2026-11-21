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

