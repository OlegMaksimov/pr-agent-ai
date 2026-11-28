package dev.pragent.service;

import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.domain.ReviewResult;

import java.util.Comparator;
import java.util.List;

/**
 * Сервис форматирования результата ревью в единый сводный Markdown-комментарий для GitHub PR (FT-08, NFT-05).
 * <p>
 * Включает в начало комментария скрытый HTML-маркер {@link #COMMENT_MARKER}, который позволяет
 * идемпотентно находить и обновлять ({@code PATCH}) ранее опубликованный комментарий бота при новых коммитах.
 */
public class CommentFormatter {

    /** Скрытый HTML-маркер для идемпотентного поиска комментария агента в ленте Pull Request (NFT-05). */
    public static final String COMMENT_MARKER = "<!-- ai-pr-review-agent -->";

    /**
     * Создаёт экземпляр форматера Markdown-комментариев {@link CommentFormatter}.
     */
    public CommentFormatter() {
    }

    /**
     * Форматирует результат анализа в читаемый Markdown-документ с вердиктом, резюме,
     * сгруппированными по критичности замечаниями и статистикой проверенных/пропущенных файлов.
     *
     * @param prInfo       метаданные проверяемого Pull Request
     * @param preparedDiff статистика подготовки диффа (включённые/пропущенные файлы, обрезка, замаскированные секреты)
     * @param reviewResult итоговый результат ревью с вердиктом и списком замечаний
     * @return готовая Markdown-строка, начинающаяся с {@link #COMMENT_MARKER}
     */
    public String format(PullRequestInfo prInfo, PreparedDiff preparedDiff, ReviewResult reviewResult) {
        StringBuilder md = new StringBuilder();
        md.append(COMMENT_MARKER).append("\n");
        md.append("## 🤖 AI Code Review — PR #").append(prInfo.number()).append(": ").append(prInfo.title()).append("\n\n");
        md.append("**Вердикт:** ").append(formatVerdictBadge(reviewResult.verdict())).append(" (`").append(reviewResult.verdict()).append("`)\n\n");
        md.append("### 📋 Резюме\n").append(reviewResult.summary()).append("\n\n");

        List<ReviewResult.Finding> sortedFindings = reviewResult.findings().stream()
                .sorted(Comparator.comparingInt(f -> f.severity().ordinal()))
                .toList();

        if (sortedFindings.isEmpty()) {
            md.append("### ✅ Замечания\nЗамечаний к проверенным изменениям не обнаружено.\n\n");
        } else {
            md.append("### 🔍 Обнаруженные замечания (").append(sortedFindings.size()).append(")\n\n");
            for (ReviewResult.Finding finding : sortedFindings) {
                md.append("- ").append(formatSeverityBadge(finding.severity()))
                        .append(" **[").append(finding.severity()).append(" / ").append(finding.category()).append("]** ")
                        .append(finding.title()).append("\n");
                md.append("  - **Файл:** `").append(finding.file()).append("`");
                if (finding.line() != null) {
                    md.append(" (строка `").append(finding.line()).append("`)");
                }
                md.append("\n");
                if (finding.details() != null && !finding.details().isBlank()) {
                    md.append("  - **Проблема:** ").append(finding.details()).append("\n");
                }
                if (finding.suggestion() != null && !finding.suggestion().isBlank()) {
                    md.append("  - **Рекомендация:** ").append(finding.suggestion()).append("\n");
                }
                md.append("\n");
            }
        }

        md.append("---\n");
        md.append("<details>\n<summary>📊 Статистика проверки (проверено файлов: ")
                .append(preparedDiff.includedFiles().size())
                .append(", пропущено: ")
                .append(preparedDiff.skippedFiles().size())
                .append(")</summary>\n\n");

        md.append("- **Объём диффа:** ").append(preparedDiff.totalChars()).append(" символов");
        if (preparedDiff.truncated()) {
            md.append(" *(применена обрезка по бюджету лимитов)*");
        }
        md.append("\n");
        if (preparedDiff.redactedSecretsCount() > 0) {
            md.append("- **Замаскировано секретов до отправки в LLM:** ").append(preparedDiff.redactedSecretsCount()).append("\n");
        }

        if (!preparedDiff.skippedFiles().isEmpty()) {
            md.append("\n**Пропущенные файлы:**\n");
            for (PreparedDiff.SkippedFile skipped : preparedDiff.skippedFiles()) {
                md.append("- `").append(skipped.filename()).append("` — `").append(skipped.reason()).append("`\n");
            }
        }
        md.append("</details>\n");

        return md.toString();
    }

    /**
     * Возвращает человекочитаемый бейдж с эмодзи для итогового вердикта ревью.
     *
     * @param verdict итоговый вердикт {@link ReviewResult.Verdict}
     * @return строковый бейдж вердикта
     */
    private static String formatVerdictBadge(ReviewResult.Verdict verdict) {
        return switch (verdict) {
            case APPROVE -> "✅ Одобрено";
            case COMMENT -> "💬 Есть рекомендации";
            case REQUEST_CHANGES -> "❌ Требуются исправления";
        };
    }

    /**
     * Возвращает цветовой индикатор-эмодзи для уровня критичности замечания.
     *
     * @param severity критичность {@link ReviewResult.Severity}
     * @return строковый индикатор критичности
     */
    private static String formatSeverityBadge(ReviewResult.Severity severity) {
        return switch (severity) {
            case CRITICAL -> "🔴";
            case MAJOR -> "🟠";
            case MINOR -> "🟡";
            case NIT -> "⚪";
        };
    }
}
