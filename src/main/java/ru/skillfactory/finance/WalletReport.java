package ru.skillfactory.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

record WalletReport(LocalDate from, LocalDate to, List<Row> rows, BigDecimal income, BigDecimal expense, int count) {
    record Row(String category, BigDecimal income, BigDecimal expense, BigDecimal budget, BigDecimal remaining) {}

    static WalletReport of(Wallet wallet, LocalDate from, LocalDate to, Collection<String> selections) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new IllegalArgumentException("Начало периода позже его окончания.");
        }
        Set<String> categories = new TreeSet<>();
        if (selections.isEmpty()) {
            categories.addAll(wallet.categories());
        } else {
            selections.forEach(name -> categories.add(Wallet.requireCategory(wallet.categories(), name)));
        }
        List<Wallet.Entry> filtered = wallet.entries().stream()
                .filter(entry -> categories.contains(entry.category()))
                .filter(entry -> from == null || !entry.date().isBefore(from))
                .filter(entry -> to == null || !entry.date().isAfter(to))
                .toList();
        List<Row> rows = categories.stream().map(category -> {
            BigDecimal budget = wallet.budgets().get(category);
            BigDecimal remaining = budget == null ? null
                    : budget.subtract(sum(wallet.entries(), Wallet.Type.EXPENSE, category));
            return new Row(category, sum(filtered, Wallet.Type.INCOME, category),
                    sum(filtered, Wallet.Type.EXPENSE, category), budget, remaining);
        }).toList();
        return new WalletReport(from, to, rows, sum(filtered, Wallet.Type.INCOME, null),
                sum(filtered, Wallet.Type.EXPENSE, null), filtered.size());
    }

    static BigDecimal sum(List<Wallet.Entry> entries, Wallet.Type type, String category) {
        return entries.stream().filter(entry -> entry.type() == type)
                .filter(entry -> category == null || category.equals(entry.category()))
                .map(Wallet.Entry::amount).reduce(Money.ZERO, BigDecimal::add);
    }

    String text() {
        StringBuilder text = new StringBuilder();
        if (from != null || to != null) {
            text.append("Период: ").append(from == null ? "с начала учёта" : from)
                    .append(" — ").append(to == null ? "по текущим данным" : to).append('\n');
        }
        text.append("Доходы: ").append(income.toPlainString())
                .append(" | Расходы: ").append(expense.toPlainString())
                .append(" | Разница: ").append(income.subtract(expense).toPlainString()).append('\n');
        if (count == 0) {
            text.append("За выбранный период и категории операций нет.\n");
        }
        if (!rows.isEmpty()) {
            text.append("Остатки бюджетов учитывают все даты.\n");
            text.append(String.format("%-45s %15s %15s %15s %15s%n",
                    "Категория", "Доходы", "Расходы", "Бюджет", "Остаток"));
            for (Row row : rows) {
                text.append(String.format("%-45s %15s %15s %15s %15s%n", row.category(),
                        show(row.income()), show(row.expense()), show(row.budget()), show(row.remaining())));
            }
        }
        return text.toString();
    }

    private static String show(BigDecimal amount) {
        return amount == null ? "—" : amount.toPlainString();
    }
}
