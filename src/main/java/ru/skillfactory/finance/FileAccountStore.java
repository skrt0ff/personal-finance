package ru.skillfactory.finance;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

final class FileAccountStore implements AccountStore, AutoCloseable {
    private final Path file;
    private final FileChannel channel;
    private final FileLock lock;

    FileAccountStore(Path path) throws IOException {
        file = path.toAbsolutePath().normalize();
        Files.createDirectories(file.getParent());
        channel = FileChannel.open(file.resolveSibling(file.getFileName() + ".lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            lock = channel.tryLock();
            if (lock == null) {
                throw new IOException("Файл открыт в другом экземпляре программы.");
            }
        } catch (IOException | OverlappingFileLockException error) {
            channel.close();
            throw new IOException("Невозможно заблокировать файл кошельков.", error);
        }
    }

    @Override
    public Map<String, Account> load() throws IOException {
        Map<String, Account> result = new LinkedHashMap<>();
        if (!Files.exists(file)) {
            return result;
        }
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
            properties.load(reader);
            if (!"1".equals(properties.getProperty("version"))) {
                throw new IllegalArgumentException("Неподдерживаемая версия файла.");
            }
            var decoder = Base64.getDecoder();
            for (String key : properties.stringPropertyNames()) {
                if (key.equals("version")) {
                    continue;
                }
                if (!key.startsWith("account.")) {
                    throw new IllegalArgumentException("Неизвестный ключ хранилища.");
                }
                String login = key.substring("account.".length());
                String[] fields = properties.getProperty(key).split(":", -1);
                if (!FinanceService.validLogin(login) || fields.length != 3
                        || decoder.decode(fields[0]).length != 16 || decoder.decode(fields[1]).length != 32) {
                    throw new IllegalArgumentException("Некорректная учётная запись.");
                }
                String csv = new String(decoder.decode(fields[2]), StandardCharsets.UTF_8);
                result.put(login, new Account(new Passwords.Digest(fields[0], fields[1]), WalletCsv.decode(csv)));
            }
        } catch (IllegalArgumentException error) {
            throw new IOException("Не удалось прочитать файл кошельков. Проверьте его формат.", error);
        }
        return result;
    }

    @Override
    public void save(Map<String, Account> accounts) throws IOException {
        Properties properties = new Properties();
        properties.setProperty("version", "1");
        var encoder = Base64.getEncoder();
        accounts.forEach((login, account) -> properties.setProperty("account." + login,
                account.password().salt() + ":" + account.password().hash() + ":"
                        + encoder.encodeToString(WalletCsv.encode(account.wallet()).getBytes(StandardCharsets.UTF_8))));
        Path temporary = Files.createTempFile(file.getParent(), ".wallets-", ".tmp");
        try {
            try (var writer = Files.newBufferedWriter(temporary)) {
                properties.store(writer, "Local wallet snapshots");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override
    public void close() throws IOException {
        try (channel) {
            lock.release();
        }
    }
}
