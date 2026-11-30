package ru.skillfactory.finance;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;

public final class Main {
    private Main() {}

    public static void main(String[] args) {
        if (args.length > 1) {
            System.err.println("Укажите максимум один аргумент: путь к файлу кошельков.");
            System.exit(1);
        }
        try (var store = new FileAccountStore(Path.of(args.length == 0 ? "data/wallets.properties" : args[0]))) {
            var terminal = System.console();
            var reader = new BufferedReader(terminal == null
                    ? new InputStreamReader(System.in, StandardCharsets.UTF_8) : terminal.reader());
            var app = new FinanceConsole(new FinanceService(store), Clock.systemDefaultZone(), System.out);
            app.run(reader, () -> {
                if (terminal != null) {
                    return terminal.readPassword();
                }
                String line = reader.readLine();
                return line == null ? null : line.toCharArray();
            }, terminal != null);
        } catch (IOException | IllegalArgumentException error) {
            System.err.println("Ошибка: " + error.getMessage());
            System.exit(1);
        }
    }
}
