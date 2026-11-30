package ru.skillfactory.finance;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

final class FinanceService {
    private static final BigDecimal WARNING_THRESHOLD = new BigDecimal("0.8");
    private final AccountStore storage;
    private Map<String, AccountStore.Account> accounts;

    FinanceService(AccountStore storage) throws IOException {
        this.storage = storage;
        accounts = Map.copyOf(storage.load());
    }

    void register(String login, char[] password) throws IOException {
        if (!validLogin(login)) {
            throw new IllegalArgumentException("Логин: 3–32 латинские буквы, цифры, дефис или подчёркивание.");
        }
        if (accounts.containsKey(login)) {
            throw new IllegalArgumentException("Этот логин уже занят.");
        }
        save(login, new AccountStore.Account(Passwords.create(password), Wallet.empty()));
    }

    void authenticate(String login, char[] password) throws IOException {
        Map<String, AccountStore.Account> loaded = Map.copyOf(storage.load());
        var account = loaded.get(login);
        if (account == null || !Passwords.matches(password, account.password())) {
            throw new IllegalArgumentException("Неверный логин или пароль.");
        }
        accounts = loaded;
    }

    Wallet wallet(String login) {
        if (login == null || !accounts.containsKey(login)) {
            throw new IllegalArgumentException("Войдите в кошелёк командой login или register.");
        }
        return accounts.get(login).wallet();
    }

    void update(String login, UnaryOperator<Wallet> action) throws IOException {
        Wallet changed = action.apply(wallet(login));
        save(login, new AccountStore.Account(accounts.get(login).password(), changed));
    }

    List<String> add(String login, Wallet.Entry entry) throws IOException {
        update(login, wallet -> wallet.add(entry));
        return alerts(wallet(login), entry.type() == Wallet.Type.EXPENSE ? entry.category() : null);
    }

    List<String> setBudget(String login, String category, BigDecimal amount) throws IOException {
        update(login, wallet -> wallet.setBudget(category, amount));
        return alerts(wallet(login), Wallet.categoryName(category));
    }

    void saveOnExit(String login) throws IOException {
        if (login != null) {
            wallet(login);
            storage.save(accounts);
        }
    }

    private void save(String login, AccountStore.Account account) throws IOException {
        Map<String, AccountStore.Account> candidate = new LinkedHashMap<>(accounts);
        candidate.put(login, account);
        storage.save(candidate);
        accounts = Map.copyOf(candidate);
    }

    private static List<String> alerts(Wallet wallet, String category) {
        List<String> alerts = new ArrayList<>();
        BigDecimal limit = category == null ? null : wallet.budgets().get(category);
        if (limit != null) {
            BigDecimal spent = WalletReport.sum(wallet.entries(), Wallet.Type.EXPENSE, category);
            if (spent.compareTo(limit) > 0) {
                alerts.add("Бюджет категории «" + category + "» превышен на " + spent.subtract(limit) + ".");
            } else if (limit.signum() > 0 && spent.compareTo(limit.multiply(WARNING_THRESHOLD)) >= 0) {
                alerts.add("По категории «" + category + "» израсходовано не менее 80% бюджета.");
            }
        }
        BigDecimal income = WalletReport.sum(wallet.entries(), Wallet.Type.INCOME, null);
        BigDecimal expense = WalletReport.sum(wallet.entries(), Wallet.Type.EXPENSE, null);
        int balance = income.compareTo(expense);
        if (balance < 0) {
            alerts.add("Расходы превысили доходы на " + expense.subtract(income) + ".");
        } else if (balance == 0 && !wallet.entries().isEmpty()) {
            alerts.add("Баланс кошелька равен нулю.");
        }
        return alerts;
    }

    static boolean validLogin(String login) {
        return login.matches("[A-Za-z0-9_-]{3,32}");
    }
}
