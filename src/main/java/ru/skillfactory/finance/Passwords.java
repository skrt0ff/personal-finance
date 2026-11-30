package ru.skillfactory.finance;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Passwords {
    record Digest(String salt, String hash) {}
    private static final int ITERATIONS = 210_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private Passwords() {}

    static Digest create(char[] password) {
        validate(password);
        byte[] salt = new byte[16];
        RANDOM.nextBytes(salt);
        var encoder = Base64.getEncoder();
        return new Digest(encoder.encodeToString(salt), encoder.encodeToString(derive(password, salt)));
    }

    static boolean matches(char[] password, Digest stored) {
        validate(password);
        var decoder = Base64.getDecoder();
        return MessageDigest.isEqual(decoder.decode(stored.hash()),
                derive(password, decoder.decode(stored.salt())));
    }

    private static void validate(char[] password) {
        if (password.length < 8 || password.length > 128) {
            throw new IllegalArgumentException("Пароль должен содержать от 8 до 128 символов.");
        }
    }

    private static byte[] derive(char[] password, byte[] salt) {
        var spec = new PBEKeySpec(password, salt, ITERATIONS, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("PBKDF2 недоступен в этой версии Java.", error);
        } finally {
            spec.clearPassword();
        }
    }
}
