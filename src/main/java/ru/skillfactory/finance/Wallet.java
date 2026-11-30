package ru.skillfactory.finance;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

record Wallet(Set<String> categories, Map<String, BigDecimal> budgets, List<Entry> entries) {
    enum Type { INCOME, EXPENSE }

    record Entry(Type type, LocalDate date, String category, BigDecimal amount) {
        Entry {
            if (type == null || date == null) {
                throw new IllegalArgumentException("Операция должна содержать тип и дату.");
            }
            category = categoryName(category);
            amount = Money.checked(amount, false);
        }
    }

    Wallet {
        categories = Set.copyOf(categories);
        budgets = Map.copyOf(budgets);
        entries = List.copyOf(entries);
        for (String name : categories) {
            if (!categoryName(name).equals(name)) {
                throw new IllegalArgumentException("Уберите пробелы по краям имени категории.");
            }
        }
        for (var budget : budgets.entrySet()) {
            requireCategory(categories, budget.getKey());
            Money.checked(budget.getValue(), true);
        }
        for (Entry entry : entries) {
            requireCategory(categories, entry.category());
        }
    }

    static Wallet empty() {
        return new Wallet(Set.of(), Map.of(), List.of());
    }

    Wallet addCategory(String raw) {
        String name = categoryName(raw);
        Set<String> changed = new LinkedHashSet<>(categories);
        if (!changed.add(name)) {
            throw new IllegalArgumentException("Категория уже существует: " + name);
        }
        return new Wallet(changed, budgets, entries);
    }

    Wallet rename(String rawOld, String rawNew) {
        String oldName = requireCategory(categories, rawOld);
        String newName = categoryName(rawNew);
        if (oldName.equals(newName)) {
            return this;
        }
        if (categories.contains(newName)) {
            throw new IllegalArgumentException("Категория уже существует: " + newName);
        }
        Set<String> changed = new LinkedHashSet<>(categories);
        changed.remove(oldName);
        changed.add(newName);
        Map<String, BigDecimal> changedBudgets = new LinkedHashMap<>(budgets);
        BigDecimal budget = changedBudgets.remove(oldName);
        if (budget != null) {
            changedBudgets.put(newName, budget);
        }
        List<Entry> changedEntries = entries.stream()
                .map(entry -> entry.category().equals(oldName)
                        ? new Entry(entry.type(), entry.date(), newName, entry.amount()) : entry)
                .toList();
        return new Wallet(changed, changedBudgets, changedEntries);
    }

    Wallet deleteCategory(String raw) {
        String name = requireCategory(categories, raw);
        if (entries.stream().anyMatch(entry -> entry.category().equals(name))) {
            throw new IllegalArgumentException("У категории есть операции. Её можно переименовать.");
        }
        Set<String> changed = new LinkedHashSet<>(categories);
        changed.remove(name);
        Map<String, BigDecimal> changedBudgets = new LinkedHashMap<>(budgets);
        changedBudgets.remove(name);
        return new Wallet(changed, changedBudgets, entries);
    }

    Wallet setBudget(String raw, BigDecimal value) {
        String name = requireCategory(categories, raw);
        Map<String, BigDecimal> changed = new LinkedHashMap<>(budgets);
        changed.put(name, Money.checked(value, true));
        return new Wallet(categories, changed, entries);
    }

    Wallet removeBudget(String raw) {
        String name = requireCategory(categories, raw);
        Map<String, BigDecimal> changed = new LinkedHashMap<>(budgets);
        if (changed.remove(name) == null) {
            throw new IllegalArgumentException("У категории нет бюджета: " + name);
        }
        return new Wallet(categories, changed, entries);
    }

    Wallet add(Entry entry) {
        requireCategory(categories, entry.category());
        List<Entry> changed = new ArrayList<>(entries);
        changed.add(entry);
        return new Wallet(categories, budgets, changed);
    }

    static String requireCategory(Set<String> categories, String raw) {
        String name = categoryName(raw);
        if (!categories.contains(name)) {
            throw new IllegalArgumentException("Категория не найдена: " + name);
        }
        return name;
    }

    static String categoryName(String raw) {
        String name = raw.strip();
        if (name.isEmpty() || name.length() > 45 || name.indexOf('|') >= 0
                || name.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Название категории должно содержать 1–45 символов без |.");
        }
        return name;
    }
}
