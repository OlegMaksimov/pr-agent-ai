package dev.pragent.domain;

import java.util.List;

/**
 * Результат предварительной обработки, классификации, фильтрации и маскирования диффа PR (FT-03, FT-04, FT-05, NFT-01).
 *
 * @param includedFiles        список файлов с очищенными и замаскированными патчами, которые будут отправлены в LLM
 * @param skippedFiles         список файлов, исключённых из отправки в LLM, с указанием причины пропуска
 * @param localFindings        локально сгенерированные замечания без участия LLM (например, артефакты, забытые в {@code .gitignore}, или превышение лимита размера PR)
 * @param truncated            {@code true}, если хотя бы один патч или список файлов был урезан по бюджету лимитов
 * @param totalChars           суммарное количество символов во всех включённых патчах {@code includedFiles}
 * @param redactedSecretsCount общее количество обнаруженных и замаскированных секретов ({@code [REDACTED]}) во всех патчах
 */
public record PreparedDiff(
        List<PreparedFile> includedFiles,
        List<SkippedFile> skippedFiles,
        List<ReviewResult.Finding> localFindings,
        boolean truncated,
        int totalChars,
        int redactedSecretsCount
) {
    /**
     * Файл, прошедший фильтрацию и подготовленный к отправке в промпт LLM.
     *
     * @param filename       путь к файлу в репозитории
     * @param status         статус файла ({@code added}, {@code modified}, {@code renamed})
     * @param additions      число добавленных строк
     * @param deletions      число удалённых строк
     * @param sanitizedPatch unified diff патч после обрезки по лимиту и маскирования секретов
     * @param truncated      {@code true}, если патч данного файла был обрезан с маркером {@code ...[TRUNCATED]...}
     */
    public record PreparedFile(
            String filename,
            String status,
            int additions,
            int deletions,
            String sanitizedPatch,
            boolean truncated
    ) {
    }

    /**
     * Файл, исключённый из отправки в LLM, с фиксированной причиной пропуска.
     *
     * @param filename путь к пропущенному файлу
     * @param reason   причина исключения файла из промпта LLM
     */
    public record SkippedFile(
            String filename,
            SkipReason reason
    ) {
    }

    /**
     * Причины пропуска файла при подготовке диффа (FT-03, FT-04, FT-05).
     */
    public enum SkipReason {
        /** Файл был удалён в PR ({@code status == "removed"}). */
        REMOVED,
        /** Бинарный файл или файл без текстового unified diff патча. */
        BINARY_OR_EMPTY_PATCH,
        /** Служебный lock-файл менеджера пакетов ({@code package-lock.json}, {@code gradle.lockfile} и т.п.). */
        LOCK_FILE,
        /** Подозрение на «шум» / артефакт сборки или IDE, который должен быть в {@code .gitignore} (порождает замечание FT-03). */
        GITIGNORE_NOISE,
        /** Автоматически сгенерированный код или маппер ({@code @Generated}, {@code *MapperImpl.java}) без ручной логики (FT-04). */
        GENERATED_CODE,
        /** Простой POJO / DTO без бизнес-логики и без аннотаций, расширяющих поведение (FT-04). */
        TRIVIAL_DTO_OR_POJO,
        /** Файл отброшен из-за превышения лимита количества файлов в одном PR ({@code maxFiles}, FT-05). */
        MAX_FILES_BUDGET_EXCEEDED,
        /** Файл отброшен из-за исчерпания суммарного лимита символов диффа ({@code maxTotalDiffChars}, FT-05). */
        TOTAL_CHARS_BUDGET_EXCEEDED
    }
}
