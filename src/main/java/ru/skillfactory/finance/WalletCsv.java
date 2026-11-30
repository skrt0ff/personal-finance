package ru.skillfactory.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class WalletCsv {
    private static final String HEADER = "record,category,amount,date";
    private static final Pattern FIELD = Pattern.compile("\"(?:[^\"]|\"\")*\"|[^\",]*");

    private WalletCsv() {}

    static String encode(Wallet wallet) {
        StringBuilder csv = new StringBuilder(HEADER).append('\n');
        wallet.categories().stream().sorted().forEach(category -> {
            BigDecimal budget = wallet.budgets().get(category);
            append(csv, "CATEGORY", category, budget == null ? "" : budget.toPlainString(), "");
        });
        wallet.entries().forEach(entry -> append(csv, entry.type().name(), entry.category(),
                entry.amount().toPlainString(), entry.date().toString()));
        return csv.toString();
    }

    static Wallet decode(String csv) {
        List<String> lines = csv.lines().toList();
        if (lines.isEmpty() || !lines.get(0).equals(HEADER)) {
            throw new IllegalArgumentException("Файл должен начинаться с заголовка " + HEADER + ".");
        }
        Set<String> categories = new LinkedHashSet<>();
        Map<String, BigDecimal> budgets = new LinkedHashMap<>();
        List<Wallet.Entry> entries = new ArrayList<>();
        for (int index = 1; index < lines.size(); index++) {
            try {
                List<String> fields = fields(lines.get(index));
                if (fields.size() != 4) {
                    throw new IllegalArgumentException("Ожидались четыре поля.");
                }
                String name = Wallet.categoryName(fields.get(1));
                if (fields.get(0).equals("CATEGORY")) {
                    if (!categories.add(name) || !fields.get(3).isEmpty()) {
                        throw new IllegalArgumentException("Повторная категория или лишняя дата.");
                    }
                    if (!fields.get(2).isEmpty()) {
                        budgets.put(name, Money.parse(fields.get(2), true));
                    }
                } else {
                    entries.add(new Wallet.Entry(Wallet.Type.valueOf(fields.get(0)),
                            LocalDate.parse(fields.get(3)), name, Money.parse(fields.get(2), false)));
                }
            } catch (IllegalArgumentException | java.time.DateTimeException error) {
                throw new IllegalArgumentException("Ошибка CSV в строке " + (index + 1) + ".", error);
            }
        }
        return new Wallet(categories, budgets, entries);
    }

    private static void append(StringBuilder csv, String type, String category, String amount, String date) {
        csv.append(type).append(',')
                .append('"').append(category.replace("\"", "\"\"")).append('"')
                .append(',').append(amount).append(',').append(date).append('\n');
    }

    private static List<String> fields(String line) {
        List<String> result = new ArrayList<>();
        var matcher = FIELD.matcher(line);
        int start = 0;
        while (true) {
            if (!matcher.region(start, line.length()).lookingAt()) {
                throw new IllegalArgumentException("Неверные кавычки.");
            }
            String field = matcher.group();
            result.add(field.startsWith("\"")
                    ? field.substring(1, field.length() - 1).replace("\"\"", "\"") : field);
            int end = matcher.end();
            if (end == line.length()) {
                return result;
            }
            if (line.charAt(end) != ',') {
                throw new IllegalArgumentException("Ожидалась запятая.");
            }
            start = end + 1;
        }
    }
}
