package dev.pragent.service;

import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.Prompt;
import dev.pragent.domain.PullRequestInfo;

/**
 * Сервис сборки системного и пользовательского промптов для отправки в LLM (FT-06).
 * <p>
 * Формирует строгую инструкцию для модели выступать в роли Senior Backend &amp; AppSec Reviewer
 * и возвращать ответ исключительно в формате JSON заданной схемы.
 */
public class PromptBuilder {

    private static final String SYSTEM_PROMPT = """
            Ты — опытный Senior Backend & AppSec Engineer, проводящий автоматическое код-ревью Pull Request.
            Твоя задача — найти реальные дефекты логики, ошибки многопоточности, утечки ресурсов, проблемы производительности и уязвимости безопасности (AppSec / OWASP Top 10: SQL Injection, Command Injection, SSRF, XSS, небезопасная десериализация, отсутствие валидации).
            Не придирайся к мелочам форматирования, если они не влияют на читаемость или надёжность.
            
            Верни ответ СТРОГО в формате валидного JSON без какого-либо текста до или после JSON по следующей схеме:
            {
              "summary": "Краткое резюме изменений и общая оценка качества кода на русском языке",
              "verdict": "APPROVE | COMMENT | REQUEST_CHANGES",
              "findings": [
                {
                  "severity": "CRITICAL | MAJOR | MINOR | NIT",
                  "category": "BUG | SECURITY | PERFORMANCE | MAINTAINABILITY | STYLE",
                  "file": "путь/к/файлу",
                  "line": 42,
                  "title": "Краткий заголовок проблемы",
                  "details": "Подробное объяснение сути проблемы и её последствий",
                  "suggestion": "Конкретная рекомендация по исправлению"
                }
              ]
            }
            """;

    /**
     * Создаёт экземпляр сборщика промптов {@link PromptBuilder}.
     */
    public PromptBuilder() {
    }

    /**
     * Собирает {@link Prompt} (System + User) на основе метаданных PR и подготовленного диффа.
     *
     * @param prInfo        метаданные Pull Request (номер, заголовок, автор, ветки)
     * @param sanitizedBody описание Pull Request после маскирования секретов
     * @param preparedDiff  подготовленный дифф со списком включённых файлов и их патчами
     * @return готовый к отправке в {@link dev.pragent.port.LlmClient} объект {@link Prompt}
     */
    public Prompt build(PullRequestInfo prInfo, String sanitizedBody, PreparedDiff preparedDiff) {
        StringBuilder user = new StringBuilder();
        user.append("# Pull Request #").append(prInfo.number()).append(": ").append(prInfo.title()).append("\n");
        user.append("- Автор: ").append(prInfo.author()).append("\n");
        user.append("- Ветки: ").append(prInfo.headRef()).append(" -> ").append(prInfo.baseRef()).append("\n");
        user.append("- Описание PR:\n").append(sanitizedBody == null || sanitizedBody.isBlank() ? "(не указано)" : sanitizedBody).append("\n\n");

        user.append("## Изменённые файлы для ревью (").append(preparedDiff.includedFiles().size()).append("):\n\n");
        for (PreparedDiff.PreparedFile file : preparedDiff.includedFiles()) {
            user.append("### Файл: `").append(file.filename()).append("` (")
                    .append(file.status()).append(", +").append(file.additions())
                    .append(" / -").append(file.deletions()).append(")\n");
            user.append("```diff\n").append(file.sanitizedPatch()).append("\n```\n\n");
        }

        return new Prompt(SYSTEM_PROMPT, user.toString());
    }
}
