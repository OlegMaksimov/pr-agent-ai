package dev.pragent.service;

import dev.pragent.domain.PreparedDiff;
import dev.pragent.domain.PullRequestInfo;
import dev.pragent.domain.ReviewResult;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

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
     * сгруппированными по критичности замечаниями и статистикой проверенных/пропущенных файлов через Stream API.
     *
     * @param prInfo       метаданные проверяемого Pull Request
     * @param preparedDiff статистика подготовки диффа (включённые/пропущенные файлы, обрезка, замаскированные секреты)
     * @param reviewResult итоговый результат ревью с вердиктом и списком замечаний
     * @return готовая Markdown-строка, начинающаяся с {@link #COMMENT_MARKER}
     */
    public String format(PullRequestInfo prInfo, PreparedDiff preparedDiff, ReviewResult reviewResult) {
        List<ReviewResult.Finding> sortedFindings = reviewResult.findings().stream()
                .sorted(Comparator.comparingInt(f -> f.severity().ordinal()))
                .toList();

        String findingsSection = sortedFindings.isEmpty()
                ? "### ✅ Замечания\nЗамечаний к проверенным изменениям не обнаружено.\n\n"
                : "### 🔍 Обнаруженные замечания (" + sortedFindings.size() + ")\n\n"
                        + sortedFindings.stream()
                        .map(CommentFormatter::formatSingleFinding)
                        .collect(Collectors.joining());

        String skippedFilesSection = preparedDiff.skippedFiles().isEmpty()
                ? ""
                : "\n**Пропущенные файлы:**\n" + preparedDiff.skippedFiles().stream()
                        .map(s -> "- `" + s.filename() + "` — `" + s.reason() + "`\n")
                        .collect(Collectors.joining());

        String redactedSection = preparedDiff.redactedSecretsCount() > 0
                ? "- **Замаскировано секретов до отправки в LLM:** " + preparedDiff.redactedSecretsCount() + "\n"
                : "";

        String truncatedNote = preparedDiff.truncated() ? " *(применена обрезка по бюджету лимитов)*" : "";

        return COMMENT_MARKER + "\n"
                + "## 🤖 AI Code Review — PR #" + prInfo.number() + ": " + prInfo.title() + "\n\n"
                + "**Вердикт:** " + formatVerdictBadge(reviewResult.verdict()) + " (`" + reviewResult.verdict() + "`)\n\n"
                + "### 📋 Резюме\n" + reviewResult.summary() + "\n\n"
                + findingsSection
                + "---\n"
                + "<details>\n<summary>📊 Статистика проверки (проверено файлов: "
                + preparedDiff.includedFiles().size() + ", пропущено: " + preparedDiff.skippedFiles().size()
                + ")</summary>\n\n"
                + "- **Объём диффа:** " + preparedDiff.totalChars() + " символов" + truncatedNote + "\n"
                + redactedSection
                + skippedFilesSection
                + "</details>\n";
    }

    /**
     * Форматирует одно замечание {@link ReviewResult.Finding} в элемент Markdown-списка.
     *
     * @param finding замечание ревью
     * @return отформатированный блок замечания
     */
    private static String formatSingleFinding(ReviewResult.Finding finding) {
        String linePart = Optional.ofNullable(finding.line())
                .map(l -> " (строка `" + l + "`)")
                .orElse("");
        String detailsPart = Optional.ofNullable(finding.details())
                .filter(d -> !d.isBlank())
                .map(d -> "  - **Проблема:** " + d + "\n")
                .orElse("");
        String suggestionPart = Optional.ofNullable(finding.suggestion())
                .filter(s -> !s.isBlank())
                .map(s -> "  - **Рекомендация:** " + s + "\n")
                .orElse("");

        return "- " + formatSeverityBadge(finding.severity())
                + " **[" + finding.severity() + " / " + finding.category() + "]** "
                + finding.title() + "\n"
                + "  - **Файл:** `" + finding.file() + "`" + linePart + "\n"
                + detailsPart
                + suggestionPart
                + "\n";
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
