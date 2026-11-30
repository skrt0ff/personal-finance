package ru.skillfactory.finance;

import java.io.BufferedReader;
import java.io.EOFException;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;

final class FinanceConsole {
    @FunctionalInterface
    interface PasswordInput {
        char[] read() throws IOException;
    }

    private final FinanceService service;
    private final Clock clock;
    private final PrintStream output;
    private String login;

    FinanceConsole(FinanceService service, Clock clock, PrintStream output) {
        this.service = service;
        this.clock = clock;
        this.output = output;
    }

    void run(BufferedReader reader, PasswordInput password, boolean interactive) throws IOException {
        output.println("Личные финансы. Введите help для списка команд.");
        while (true) {
            if (interactive) {
                output.print(login == null ? "> " : login + "> ");
                output.flush();
            }
            String line = reader.readLine();
            if (line == null || line.strip().equals("exit")) {
                service.saveOnExit(login);
                return;
            }
            if (!line.isBlank()) {
                try {
                    execute(line.strip(), password);
                } catch (EOFException error) {
                    service.saveOnExit(login);
                    return;
                } catch (IllegalArgumentException | IOException error) {
                    output.println("Ошибка: " + error.getMessage());
                }
            }
        }
    }

    private void execute(String line, PasswordInput password) throws IOException {
        String[] tokens = line.split("\\s+", 2);
        String command = tokens[0];
        String args = tokens.length == 1 ? "" : tokens[1].strip();
        switch (command) {
            case "help" -> help();
            case "register", "login" -> authenticate(command, args, password);
            case "logout" -> {
                service.saveOnExit(login);
                login = null;
                output.println("Вы вышли из кошелька.");
            }
            case "category" -> updateCategory(args);
            case "categories" -> {
                var wallet = service.wallet(login);
                output.println(wallet.categories().isEmpty() ? "Категорий пока нет."
                        : String.join(", ", wallet.categories().stream().sorted().toList()));
            }
            case "rename" -> {
                String[] parts = fields(args);
                if (parts.length != 2) {
                    throw new IllegalArgumentException("Использование: rename <старое> | <новое>");
                }
                service.update(login, wallet -> wallet.rename(parts[0], parts[1]));
                output.println("Категория переименована.");
            }
            case "category-delete" -> {
                service.update(login, wallet -> wallet.deleteCategory(args));
                output.println("Категория удалена.");
            }
            case "budget" -> {
                String[] parts = amountAndCategory(args);
                service.setBudget(login, parts[1], Money.parse(parts[0], true)).forEach(output::println);
                output.println("Бюджет сохранён.");
            }
            case "budget-clear" -> {
                service.update(login, wallet -> wallet.removeBudget(args));
                output.println("Бюджет удалён.");
            }
            case "income", "expense" -> record(command, args);
            case "report" -> output.print(report(args).text());
            case "report-file" -> {
                String text = report("").text();
                writeFile(args, text);
                output.println("Отчёт сохранён.");
            }
            case "export" -> {
                writeFile(args, WalletCsv.encode(service.wallet(login)));
                output.println("CSV сохранён.");
            }
            case "import-replace" -> {
                service.wallet(login);
                Wallet imported = WalletCsv.decode(Files.readString(path(args)));
                service.update(login, previous -> imported);
                output.println("Кошелёк заменён данными из CSV.");
            }
            default -> throw new IllegalArgumentException("Неизвестная команда. Введите help.");
        }
    }

    private void authenticate(String command, String targetLogin, PasswordInput password) throws IOException {
        if (!FinanceService.validLogin(targetLogin)) {
            throw new IllegalArgumentException("Укажите логин из 3–32 латинских букв, цифр, дефиса или подчёркивания.");
        }
        output.print("Пароль: ");
        output.flush();
        char[] value = password.read();
        if (value == null) {
            throw new EOFException();
        }
        try {
            if (command.equals("register")) {
                service.register(targetLogin, value);
            } else {
                service.authenticate(targetLogin, value);
            }
            login = targetLogin;
            output.println("Активный кошелёк: " + login);
        } finally {
            Arrays.fill(value, '\0');
        }
    }

    private void updateCategory(String name) throws IOException {
        service.update(login, wallet -> wallet.addCategory(name));
        output.println("Категория создана.");
    }

    private void record(String command, String args) throws IOException {
        String[] dateParts = fields(args);
        if (dateParts.length > 2) {
            throw new IllegalArgumentException("Использование: " + command + " <сумма> <категория> [| ГГГГ-ММ-ДД]");
        }
        String[] parts = amountAndCategory(dateParts[0]);
        LocalDate date = dateParts.length == 2 ? date(dateParts[1]) : LocalDate.now(clock);
        Wallet.Type type = command.equals("income") ? Wallet.Type.INCOME : Wallet.Type.EXPENSE;
        var entry = new Wallet.Entry(type, date, parts[1], Money.parse(parts[0], false));
        service.add(login, entry).forEach(output::println);
        output.println("Операция сохранена.");
    }

    private WalletReport report(String args) {
        Wallet wallet = service.wallet(login);
        if (args.isBlank()) {
            return WalletReport.of(wallet, null, null, List.of());
        }
        List<String> selections = List.of(fields(args));
        String[] range = selections.get(0).split("\\s+");
        if (range.length == 2 && (range[0].matches("\\d{4}-.*") || range[1].matches("\\d{4}-.*"))) {
            return WalletReport.of(wallet, date(range[0]), date(range[1]), selections.subList(1, selections.size()));
        }
        return WalletReport.of(wallet, null, null, selections);
    }

    private static String[] amountAndCategory(String args) {
        String[] parts = args.split("\\s+", 2);
        if (parts.length != 2 || parts[1].isBlank()) {
            throw new IllegalArgumentException("После команды укажите сумму и категорию.");
        }
        return parts;
    }

    private static String[] fields(String args) {
        return Arrays.stream(args.split("\\|", -1)).map(String::strip).toArray(String[]::new);
    }

    private static LocalDate date(String text) {
        try {
            return LocalDate.parse(text);
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("Укажите дату в формате ГГГГ-ММ-ДД.");
        }
    }

    private static Path path(String args) {
        if (args.isBlank()) {
            throw new IllegalArgumentException("Укажите путь к файлу.");
        }
        return Path.of(args);
    }

    private static void writeFile(String destination, String content) throws IOException {
        Files.writeString(path(destination), content, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
    }

    private void help() {
        output.println("""
                register <логин>              Создать пользователя. Пароль вводится отдельно.
                login <логин>                  Войти по паролю.
                logout                         Выйти из кошелька.
                category <имя>                 Создать категорию, например category Продукты.
                categories                     Показать категории.
                rename <старое> | <новое>      Переименовать категорию и её операции.
                category-delete <имя>          Удалить категорию без операций.
                budget <сумма> <категория>     Назначить или изменить бюджет.
                budget-clear <категория>       Убрать бюджет категории.
                income 30000 Зарплата          Записать доход.
                expense 125.50 Продукты        Записать расход.
                income/expense … | ГГГГ-ММ-ДД  Указать дату операции. По умолчанию сегодня.
                report                         Показать общую сводку.
                report Продукты | Такси        Показать выбранные категории.
                report 2026-11-01 2026-11-30 | Продукты
                                               Показать отчёт за период.
                report-file <файл>             Сохранить общую сводку в текстовый файл.
                export <файл.csv>              Сохранить снимок своего кошелька.
                import-replace <файл.csv>      Заменить свой кошелёк снимком.
                exit                           Сохранить данные и закрыть приложение.
                """);
    }
}
