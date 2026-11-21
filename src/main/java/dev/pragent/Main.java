package dev.pragent;

/**
 * Входной адаптер (Driving Adapter / CLI Entrypoint) приложения PR Review AI Agent.
 * <p>
 * Отвечает за загрузку {@link dev.pragent.domain.Config} (из ConfigMap/файла, Vault-секретов, переменных окружения и аргументов CLI),
 * инициализацию HTTP-адаптеров (или {@code StubLlmClient} для режима {@code --dry-run}),
 * запуск {@link dev.pragent.service.ReviewService} и возврат корректного кода завершения процессу ОС / GitHub Actions.
 */
public class Main {

    /**
     * Закрытый конструктор утилитного класса точки входа.
     */
    private Main() {
    }

    /**
     * Точка входа CLI-приложения.
     *
     * @param args аргументы командной строки (например, {@code --repo owner/name --pr 42 --dry-run})
     */
    public static void main(String[] args) {
        throw new UnsupportedOperationException("TODO: Gate 5");
    }
}
