package ru.skillfactory.finance;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class FinanceChecks {
    private static final LocalDate FIRST = LocalDate.of(2026, 11, 1);
    private static final LocalDate SECOND = LocalDate.of(2026, 11, 2);
    private static final String FOOD = "Еда";
    private static final String SALARY = "Зарплата";
    private static final String PASSWORD = "test-example-password";

    private FinanceChecks() {}

    public static void main(String[] args) throws Exception {
        test("money with comma and exact cents", dir -> {
            equal(amount("0.30"), amount("0.10").add(Money.parse("0,20", false)));
            fails(IllegalArgumentException.class, () -> Money.parse("0.001", false));
        });
        test("invalid and zero transactions", dir -> {
            for (String invalid : List.of("", "-1", "0", "12e4", "1000000000000")) {
                fails(IllegalArgumentException.class, () -> Money.parse(invalid, false));
            }
            equal(amount("0"), Money.parse("0", true));
        });
        test("category validation and duplicates", dir -> {
            var wallet = Wallet.empty().addCategory(FOOD);
            fails(IllegalArgumentException.class, () -> wallet.addCategory(" "));
            fails(IllegalArgumentException.class, () -> wallet.addCategory(" Еда "));
            fails(IllegalArgumentException.class, () -> wallet.addCategory("a|b"));
        });
        test("transaction with unknown category", dir ->
                fails(IllegalArgumentException.class,
                        () -> Wallet.empty().add(entry(Wallet.Type.EXPENSE, FIRST, FOOD, "1"))));
        test("multiple income and expense categories", dir -> {
            var wallet = exampleWallet();
            var report = WalletReport.of(wallet, null, null, List.of());
            equal(amount("100"), report.income());
            equal(amount("55.25"), report.expense());
            equal(amount("44.75"), report.income().subtract(report.expense()));
        });
        test("inclusive range and multiple filters", dir -> {
            var report = WalletReport.of(exampleWallet(), FIRST, FIRST, List.of(FOOD, SALARY, FOOD));
            equal(2, report.count());
            equal(amount("100"), report.income());
            equal(amount("30.25"), report.expense());
            equal(2, report.rows().size());
        });
        test("empty and invalid report filters", dir -> {
            var wallet = exampleWallet();
            equal(0, WalletReport.of(wallet, SECOND.plusDays(1), null, List.of()).count());
            fails(IllegalArgumentException.class, () -> WalletReport.of(wallet, SECOND, FIRST, List.of()));
            fails(IllegalArgumentException.class, () -> WalletReport.of(wallet, null, null, List.of("Такси")));
        });
        test("budget remaining uses all dates", dir -> {
            var report = WalletReport.of(exampleWallet(), SECOND, SECOND, List.of(FOOD));
            var row = report.rows().get(0);
            equal(amount("25"), row.expense());
            equal(amount("4.75"), row.remaining());
        });
        test("change and clear budget", dir -> {
            var wallet = exampleWallet().setBudget(FOOD, amount("100"));
            equal(amount("100"), wallet.budgets().get(FOOD));
            equal(null, wallet.removeBudget(FOOD).budgets().get(FOOD));
        });
        test("rename preserves transactions and budget", dir -> {
            var wallet = exampleWallet().rename(FOOD, "Продукты");
            equal(amount("60"), wallet.budgets().get("Продукты"));
            equal(amount("55.25"), WalletReport.of(wallet, null, null, List.of("Продукты")).expense());
            truth(!wallet.categories().contains(FOOD), "Old category should be removed.");
        });
        test("category removal protects transaction history", dir -> {
            var wallet = exampleWallet().addCategory("Такси").setBudget("Такси", amount("20"));
            fails(IllegalArgumentException.class, () -> wallet.deleteCategory(FOOD));
            truth(wallet.deleteCategory("Такси").budgets().get("Такси") == null, "Unused budget should be removed.");
        });
        test("CSV round trip with quotes, commas and Cyrillic", dir -> {
            String category = "Еда, \"кофе\"";
            var wallet = exampleWallet().addCategory(category).setBudget(category, amount("50"))
                    .add(entry(Wallet.Type.EXPENSE, SECOND, category, "20"));
            equal(wallet, WalletCsv.decode(WalletCsv.encode(wallet)));
        });
        test("CSV rejects corrupt or incomplete data", dir -> {
            fails(IllegalArgumentException.class, () -> WalletCsv.decode("bad\n"));
            fails(IllegalArgumentException.class,
                    () -> WalletCsv.decode("record,category,amount,date\nEXPENSE,Еда,1,2026-11-01\n"));
            fails(IllegalArgumentException.class,
                    () -> WalletCsv.decode("record,category,amount,date\nCATEGORY,\"bad,1,\n"));
        });
        test("registration and login use separate wallets", dir -> {
            var service = new FinanceService(new MemoryStore());
            register(service, "alice");
            register(service, "bobby");
            service.update("alice", wallet -> wallet.addCategory(FOOD));
            service.authenticate("bobby", PASSWORD.toCharArray());
            equal(Wallet.empty(), service.wallet("bobby"));
            equal(List.of(FOOD), List.copyOf(service.wallet("alice").categories()));
        });
        test("password hashes use independent salts", dir -> {
            var first = Passwords.create(PASSWORD.toCharArray());
            var second = Passwords.create(PASSWORD.toCharArray());
            truth(!first.equals(second), "Identical passwords need different stored digests.");
            truth(Passwords.matches(PASSWORD.toCharArray(), first), "Stored digest should match.");
        });
        test("invalid logins, duplicate users and wrong password", dir -> {
            var service = new FinanceService(new MemoryStore());
            fails(IllegalArgumentException.class, () -> register(service, "bad login"));
            register(service, "alice");
            fails(IllegalArgumentException.class, () -> register(service, "alice"));
            fails(IllegalArgumentException.class, () -> service.authenticate("alice", "incorrect".toCharArray()));
            fails(IllegalArgumentException.class, () -> service.wallet(null));
        });
        test("alerts for threshold, zero balance and overspending", dir -> {
            var service = new FinanceService(new MemoryStore());
            register(service, "alice");
            service.update("alice", wallet -> wallet.addCategory(FOOD).addCategory(SALARY));
            service.setBudget("alice", FOOD, amount("100"));
            service.add("alice", entry(Wallet.Type.INCOME, FIRST, SALARY, "80"));
            List<String> first = service.add("alice", entry(Wallet.Type.EXPENSE, FIRST, FOOD, "80"));
            truth(first.stream().anyMatch(message -> message.contains("80%")), "80% warning expected.");
            truth(first.stream().anyMatch(message -> message.contains("равен нулю")), "Zero balance expected.");
            List<String> second = service.add("alice", entry(Wallet.Type.EXPENSE, SECOND, FOOD, "30"));
            truth(second.stream().anyMatch(message -> message.contains("превышен на 10.00")), "Budget warning expected.");
            truth(second.stream().anyMatch(message -> message.contains("доходы на 30.00")), "Balance warning expected.");
        });
        test("failed write keeps current wallet", dir -> {
            var store = new MemoryStore();
            var service = new FinanceService(store);
            register(service, "alice");
            store.fail = true;
            fails(IOException.class, () -> service.update("alice", wallet -> wallet.addCategory(FOOD)));
            equal(Wallet.empty(), service.wallet("alice"));
        });
        test("file reload, login named version and storage lock", dir -> {
            Path file = dir.resolve("wallets.properties");
            try (var store = new FileAccountStore(file)) {
                var service = new FinanceService(store);
                register(service, "version");
                service.update("version", ignored -> exampleWallet());
                service.saveOnExit("version");
                fails(IOException.class, () -> {
                    try (var duplicate = new FileAccountStore(file)) {
                        duplicate.load();
                    }
                });
            }
            truth(!Files.readString(file).contains(PASSWORD), "Do not persist plaintext passwords.");
            try (var store = new FileAccountStore(file)) {
                var service = new FinanceService(store);
                service.authenticate("version", PASSWORD.toCharArray());
                equal(exampleWallet(), service.wallet("version"));
            }
        });
        test("console round trip with CSV and text report", dir -> {
            var service = new FinanceService(new MemoryStore());
            var bytes = new ByteArrayOutputStream();
            try (var output = new PrintStream(bytes, true, StandardCharsets.UTF_8)) {
                var app = new FinanceConsole(service,
                        Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC), output);
                Path csv = dir.resolve("copy.csv");
                Path report = dir.resolve("report.txt");
                String commands = "register alice\ncategory Продукты\nbudget 100 Продукты\n"
                        + "expense 80 Продукты | 2026-11-15\nexpense 1 Неизвестная\n"
                        + "export " + csv + "\nexpense 10 Продукты\nimport-replace " + csv
                        + "\nreport 2026-11-01 2026-11-30 | Продукты\nreport-file " + report + "\nlogout\n"
                        + "login alice\nreport\nexit\n";
                app.run(new BufferedReader(new StringReader(commands)), PASSWORD::toCharArray, false);
                String result = bytes.toString(StandardCharsets.UTF_8);
                truth(result.contains("Категория не найдена"), "Missing category warning expected.");
                truth(result.contains("Период: 2026-11-01"), "Filtered report expected.");
                truth(Files.readString(report).contains("Расходы: 80.00"), "Saved report should reflect import.");
                equal(1, service.wallet("alice").entries().size());
            }
        });
        System.out.println("Все 20 проверок пройдены.");
    }

    private static BigDecimal amount(String input) {
        return Money.parse(input, true);
    }

    private static Wallet.Entry entry(Wallet.Type type, LocalDate date, String category, String amount) {
        return new Wallet.Entry(type, date, category, amount(amount));
    }

    private static Wallet exampleWallet() {
        return Wallet.empty().addCategory(FOOD).addCategory(SALARY).setBudget(FOOD, amount("60"))
                .add(entry(Wallet.Type.INCOME, FIRST, SALARY, "100"))
                .add(entry(Wallet.Type.EXPENSE, FIRST, FOOD, "30.25"))
                .add(entry(Wallet.Type.EXPENSE, SECOND, FOOD, "25"));
    }

    private static void register(FinanceService service, String login) throws IOException {
        service.register(login, PASSWORD.toCharArray());
    }

    private static void test(String name, Scenario test) throws Exception {
        Path dir = Files.createTempDirectory("finance-test-");
        try {
            test.run(dir);
            System.out.println("OK " + name);
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                    Files.delete(path);
                }
            }
        }
    }

    private static void equal(Object expected, Object actual) {
        truth(Objects.equals(expected, actual), "Expected " + expected + " but received " + actual);
    }

    private static void truth(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }

    private static void fails(Class<? extends Exception> expected, Checked action) throws Exception {
        try {
            action.run();
        } catch (Exception error) {
            if (expected.isInstance(error)) {
                return;
            }
            throw error;
        }
        throw new AssertionError("Expected " + expected.getSimpleName());
    }

    @FunctionalInterface
    private interface Scenario {
        void run(Path dir) throws Exception;
    }

    @FunctionalInterface
    private interface Checked {
        void run() throws Exception;
    }

    private static final class MemoryStore implements AccountStore {
        private Map<String, Account> saved = Map.of();
        private boolean fail;

        @Override
        public Map<String, Account> load() {
            return saved;
        }

        @Override
        public void save(Map<String, Account> accounts) throws IOException {
            if (fail) {
                throw new IOException("Mock storage error");
            }
            saved = Map.copyOf(accounts);
        }
    }
}
