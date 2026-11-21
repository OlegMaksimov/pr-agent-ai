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
