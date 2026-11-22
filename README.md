# PR Review AI Agent

Автоматический AI-агент для первичного ревью входящих Pull Request'ов на GitHub. Создан для снижения нагрузки на ревьюера (снятие типовых замечаний к коду, сгенерированному coding-агентами и контрибьюторами без самопроверки) и запускается за минимальное время без выделенной инфраструктуры.

---

## Архитектурный вижен (Gate 1)

### 1. Сравнение архитектурных вариантов

| Критерий | Вариант 1: GitHub Action + Stateless CLI (Выбор для MVP) | Вариант 2: Standalone Webhook-сервис | Вариант 3: GitHub App (Marketplace / Self-hosted) |
| :--- | :--- | :--- | :--- |
| **Инфраструктура** | **Zero-infra.** Запускается на эфемерном раннере GitHub Actions. Состояние хранится в самом PR (комментарий с маркером). | Требует хостинг (VPS/Cloud Run), публичный HTTPS endpoint, секреты вебхука, мониторинг. | Требует хостинг бэкенда + регистрацию GitHub App, управление установками и приватным ключом (JWT). |
| **Time-to-Value (запуск до первой пользы)** | **~15–40 минут.** Достаточно собрать fat-jar, положить `.github/workflows/ai-review.yml` и задать `LLM_API_KEY` в Secrets. | **4–8 часов.** Написание сервера, настройка TLS, деплой, привязка вебхуков к репозиториям. | **1–2 дня.** Регистрация App, реализация OAuth/Installation token flow, деплой. |
| **Безопасность** | Встроенный `GITHUB_TOKEN` с минимальными правами (`contents: read`, `pull-requests: write`). Код PR **не выполняется** — анализируется только diff через GitHub REST API. | Нужно валидировать `X-Hub-Signature-256`, защищать endpoint от DDoS, хранить долгоживущий PAT. | Лучшая модель прав (fine-grained per-installation tokens), но избыточно сложная для старта за 1 час. |
| **Стоимость поддержки** | **Минимальная.** Нет серверов, которые могут упасть ночью. Логи каждого прогона видны прямо во вкладке Actions. | Постоянная поддержка аптайма сервера, ротация логов, обновление сертификатов. | Средняя/высокая: поддержка как сервера, так и жизненного цикла GitHub App. |
| **Локальная отладка и тестируемость** | **Отличная.** Обычный CLI (`--dry-run`), можно запустить локально на любом публичном PR без деплоя. | Требует туннелирования (`ngrok`) или моков вебхук-пейлоадов. | Сложная локальная эмуляция App-авторизации. |

**Выбор:** **Вариант 1 (Stateless CLI + GitHub Actions)**. Благодаря **Hexagonal Architecture (Ports & Adapters)** доменное ядро полностью изолировано от способа доставки и при необходимости может быть обёрнуто в Webhook-сервис или GitHub App без изменения бизнес-логики.

---

### 2. Технологический стек и паттерны

- **Язык и рантайм:** Java 24 (`record`, pattern matching, стандартный `java.net.http.HttpClient`).
- **Сборка:** Gradle 8.14 (Kotlin DSL), упаковка в единый исполняемый `fat-jar`.
- **Зависимости (KISS & YAGNI):**
  - *Runtime:* `com.fasterxml.jackson.core:jackson-databind` (парсинг JSON для GitHub REST API и OpenAI-совместимого LLM API).
  - *Test:* JUnit 5 + AssertJ + In-Memory Fake реализации портов.
- **Паттерны проектирования:**
  - *Hexagonal Architecture (Ports & Adapters)* — изоляция доменного ядра от внешних HTTP API (`GitHubApi`, `LlmClient`).
  - *Pipeline / Chain of Steps* — последовательная очистка диффа (`DiffPreparer` → `SecretRedactor` → `PromptBuilder`).
  - *Declarative Rules (Open/Closed)* — декларативные правила фильтрации шумовых файлов и маскирования секретов.
  - *Strategy / Policy* — переключение между боевым `OpenAiCompatibleLlmClient` и офлайн `StubLlmClient` (`--dry-run`).
  - *Idempotent Upsert* — обновление единственного комментария бота в PR по скрытому HTML-маркеру `<!-- ai-pr-review-agent -->`.
  - *Fail-Open / Graceful Degradation* — сбои внешней LLM не блокируют CI-пайплайн разработчиков.

---

### 3. Контекстная диаграмма (C4 System Context)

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

---

### 4. Компонентная диаграмма (Hexagonal Architecture / Ports & Adapters)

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

## Системный анализ, требования и диаграммы (Gate 2)

Подробная документация по архитектуре, требованиям и алгоритмам работы сохранена в папке [`docs/`](docs/):
- [`docs/01-architecture-vision.md`](docs/01-architecture-vision.md) — Архитектурный вижен, таблица компромиссов, стек и диаграммы C4 Context + Hexagonal Components.
- [`docs/02-system-requirements.md`](docs/02-system-requirements.md) — Функциональные требования (`FT-01..FT-08`), Нефункциональные требования (`NFT-01..NFT-06`) и `Out of Scope` (включая границы SAST/AppSec).
- [`docs/03-flows-and-sequences.md`](docs/03-flows-and-sequences.md) — Блок-схема алгоритма работы (Mermaid Flowchart) и Диаграмма последовательности (Mermaid UML Sequence Diagram).
- [`docs/04-test-model.md`](docs/04-test-model.md) — Тест-модель и матрица трассировки 28 тест-кейсов (57 параметризованных прогонов) к ФТ и НФТ (Gate 3).

