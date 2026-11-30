package ru.skillfactory.finance;

import java.io.IOException;
import java.util.Map;

interface AccountStore {
    record Account(Passwords.Digest password, Wallet wallet) {}

    Map<String, Account> load() throws IOException;
    void save(Map<String, Account> accounts) throws IOException;
}
