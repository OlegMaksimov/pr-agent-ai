# PR Review AI Agent

Автоматический AI-агент для первичного ревью входящих Pull Request'ов на GitHub. Создан для снижения нагрузки на ревьюера (снятие типовых замечаний к коду, сгенерированному coding-агентами и контрибьюторами без самопроверки) и запускается за минимальное время без выделенной инфраструктуры.

---

## Быстрый старт (Time-to-Value < 15 минут)

### 1. Сборка и запуск тестов (Java 24 + Gradle 8.14)

```bash
./gradlew test javadoc fatJar
```

Собранный исполняемый архив появится по пути `build/libs/pr-review-agent-1.0.0-all.jar`.

---

### 2. Локальный и боевой запуск

**Локальная проверка на любом публичном PR (`--dry-run` без ключей):**
```bash
java -jar build/libs/pr-review-agent-1.0.0-all.jar \
  --config config/pr-agent.properties \
  --repo junit-team/junit5 \
  --pr 4000 \
  --dry-run \
  --output demo/dry-run-junit5-pr4000.md
```

**Боевой запуск с публикацией комментария в PR на GitHub:**
```bash
java -jar build/libs/pr-review-agent-1.0.0-all.jar \
  --config config/pr-agent.properties \
  --secrets-file config/vault-secrets.properties \
  --repo OlegMaksimov/pr-review-sandbox \
  --pr 1 \
  --output demo/sandbox-pr1-review.md
```

<details>
<summary>💻 Примеры запуска на Windows (PowerShell / CMD)</summary>

#### Сборка проекта
*PowerShell:*
```powershell
.\gradlew.bat test javadoc fatJar
```

*CMD:*
```bat
gradlew.bat test javadoc fatJar
```

#### Вариант А: Боевой запуск с публикацией комментария в PR на GitHub (тариф OpenCode Go)

1) **Через файл секретов `config\vault-secrets.properties`** (скопируй [`config/vault-secrets.example.properties`](config/vault-secrets.example.properties) в `config/vault-secrets.properties` и укажи `github.token` и `llm.api.key`):

*PowerShell:*
```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --secrets-file "config\vault-secrets.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --output "demo\sandbox-pr1-review.md"
```

*CMD:*
```bat
"%JAVA_HOME%\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --secrets-file "config\vault-secrets.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --output "demo\sandbox-pr1-review.md"
```

2) **С передачей токенов напрямую в строке запуска:**

*PowerShell:*
```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --github-token "ТВОЙ_GITHUB_TOKEN" --llm-api-key "ТВОЙ_OPENCODE_GO_KEY" --output "demo\sandbox-pr1-review.md"
```

*CMD:*
```bat
"%JAVA_HOME%\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --github-token "ТВОЙ_GITHUB_TOKEN" --llm-api-key "ТВОЙ_OPENCODE_GO_KEY" --output "demo\sandbox-pr1-review.md"
```

#### Вариант Б: Безопасный запуск `--dry-run` (без публикации комментария на GitHub)

1) **С реальной нейросетью `claude-haiku-5-5` из тарифа OpenCode Go:**

*PowerShell:*
```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --llm-api-key "ТВОЙ_OPENCODE_GO_KEY" --dry-run --output "demo\sandbox-pr1-review.md"
```

*CMD:*
```bat
"%JAVA_HOME%\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo OlegMaksimov/pr-review-sandbox --pr 1 --llm-api-key "ТВОЙ_OPENCODE_GO_KEY" --dry-run --output "demo\sandbox-pr1-review.md"
```

2) **Полностью без ключей (`StubLlmClient`) на любом публичном PR из GitHub:**

*PowerShell:*
```powershell
& "$env:JAVA_HOME\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo junit-team/junit5 --pr 4000 --dry-run --output "demo\dry-run-junit5-pr4000.md"
```

*CMD:*
```bat
"%JAVA_HOME%\bin\java.exe" -jar "build\libs\pr-review-agent-1.0.0-all.jar" --config "config\pr-agent.properties" --repo junit-team/junit5 --pr 4000 --dry-run --output "demo\dry-run-junit5-pr4000.md"
```

</details>

Примеры сгенерированных отчётов на реальных PR из GitHub лежат в папке [`demo/`](demo/):
- [`demo/dry-run-junit5-pr4000.md`](demo/dry-run-junit5-pr4000.md) (`junit-team/junit5#4000`)
- [`demo/dry-run-review-sample.md`](demo/dry-run-review-sample.md) (`octocat/Hello-World#6`)

### 3. Боевой запуск и иерархия конфигурации (ConfigMap / Vault / Env / CLI)

Агент поддерживает 4 уровня конфигурации (по возрастанию приоритета, `FT-01`):
1. **Дефолты в коде:** модель `claude-haiku-5-5` (альтернативный пресет `gemini-4-argon`), лимиты `20 файлов / 4000 символов на файл / 30000 символов суммарно`.
2. **Файл конфигурации / ConfigMap (`--config config/pr-agent.properties` или `PR_AGENT_CONFIG_FILE`):** несекретные параметры.
3. **Секреты из Vault / Secret Store (`--secrets-file /vault/secrets/pr-agent.properties` или `PR_AGENT_SECRETS_FILE`):** изолированные токены `github.token` и `llm.api.key`.
4. **Переменные окружения и CLI-аргументы:** `GITHUB_TOKEN`, `LLM_API_KEY`, `LLM_MODEL`, `--repo`, `--pr`, `--dry-run`.

### 4. Подключение в GitHub Actions

Готовый workflow находится в [`.github/workflows/ai-review.yml`](.github/workflows/ai-review.yml):
- Запускается на событиях `pull_request` (`opened`, `synchronize`, `reopened`, `ready_for_review`, `review_requested`).
- Использует минимальные права `contents: read` и `pull-requests: write` (код из PR никогда не исполняется — `NFT-02`).
- Идемпотентно обновляет (`PATCH`) единственный сводный комментарий в PR по скрытому маркеру `<!-- ai-pr-review-agent -->` (`FT-08`, `NFT-05`).
- Работает по принципу **Fail-Open** (`NFT-03`): при временной недоступности внешней LLM не блокирует CI разработчикам.

---

## Документация проекта (Архитектура, Системный анализ и Тест-модель)

Все артефакты проектирования и тестирования сохранены в папке [`docs/`](docs/):
- [`docs/01-architecture-vision.md`](docs/01-architecture-vision.md) — Архитектурный вижен, таблица компромиссов, стек и диаграммы C4 Context + Hexagonal Components (Gate 1).
- [`docs/02-system-requirements.md`](docs/02-system-requirements.md) — Функциональные требования (`FT-01..FT-08`), Нефункциональные требования (`NFT-01..NFT-06`) и `Out of Scope` с границами SAST/AppSec (Gate 2).
- [`docs/03-flows-and-sequences.md`](docs/03-flows-and-sequences.md) — Блок-схема алгоритма работы (Mermaid Flowchart) и Диаграмма последовательности (Mermaid UML Sequence Diagram) (Gate 2).
- [`docs/04-test-model.md`](docs/04-test-model.md) — Тест-модель и матрица трассировки 28 тест-кейсов (65 параметризованных и интеграционных прогонов) к ФТ и НФТ (Gate 3).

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

---

### 2. Контекстная диаграмма (C4 System Context)

```mermaid
flowchart TB
    Contributor(["👤 Контрибьютор<br/>(автор PR / coding-агент)"])
    Reviewer(["👤 Роман<br/>(Tech Lead / Reviewer)"])

    subgraph GitHub ["GitHub Platform"]
        PR["📦 GitHub Pull Request<br/>(Diff, Files, Comments)"]
        Actions["⚙️ GitHub Actions Runner<br/>(Триггер: pull_request / review_requested)"]
    end

    Agent["🤖 PR Review AI Agent<br/>(Java 24 Stateless CLI)"]
    LLM["🧠 OpenAI-Compatible LLM API<br/>(Claude Haiku / Gemini 4 Argon / OpenRouter)"]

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

### 3. Компонентная диаграмма (Hexagonal Architecture / Ports & Adapters)

```mermaid
flowchart LR
    subgraph Driving ["Driving Adapter (Вход)"]
        CLI["Main (CLI & Env Parser)<br/>--dry-run | GitHub Action Env"]
    end

    subgraph Core ["Domain Core (Ядро приложения — чистая Java 24)"]
        Config["Config<br/>(ConfigMap / Vault / Env / CLI)"]
        Orchestrator["ReviewService<br/>(Оркестратор пайплайна & Fail-Open)"]

        subgraph Pipeline ["Diff & Prompt Pipeline"]
            Filter["DiffPreparer<br/>(Детекция .gitignore-шума, фильтр DTO & бюджет лимитов)"]
            Redactor["SecretRedactor<br/>(Маскирование секретов по правилам)"]
            Prompt["PromptBuilder<br/>(System + User Prompt)"]
        end

        subgraph OutputProcessing ["Response Processing"]
            Parser["ReviewParser<br/>(Устойчивый парсинг JSON & слияние замечаний)"]
            Formatter["CommentFormatter<br/>(Markdown + идемпотентный HTML-маркер)"]
        end

        GitHubPort(["Interface: GitHubApi Port"])
        LlmPort(["Interface: LlmClient Port"])
    end

    subgraph Driven ["Driven Adapters (Инфраструктура)"]
        HttpGH["HttpGitHubApi<br/>(JDK HttpClient + Jackson)"]
        HttpLLM["OpenAiCompatibleLlmClient<br/>(JDK HttpClient + Retry 429/5xx)"]
        StubLLM["StubLlmClient<br/>(Офлайн-стратегия для --dry-run)"]
        FakeAdapters["In-Memory Fakes<br/>(Потокобезопасные фейки для TDD тестов)"]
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
