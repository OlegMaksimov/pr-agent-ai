package dev.pragent.domain;

/**
 * Информация об одном изменённом файле в составе Pull Request (FT-03, FT-04, FT-05).
 *
 * @param filename  относительный путь к файлу от корня репозитория (например, {@code src/main/App.java})
 * @param status    статус изменения файла в Git ({@code added}, {@code modified}, {@code removed}, {@code renamed})
 * @param additions количество добавленных строк в файле
 * @param deletions количество удалённых строк в файле
 * @param patch     текстовый unified diff патч изменений (для бинарных или слишком крупных файлов может быть {@code null})
 */
public record PullRequestFile(
        String filename,
        String status,
        int additions,
        int deletions,
        String patch
) {
}
