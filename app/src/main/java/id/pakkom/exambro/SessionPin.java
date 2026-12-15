package id.pakkom.exambro;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class SessionPin {
    static boolean valid(String input) {
        return input != null && input.matches("[0-9]{8,12}");
    }

    private static byte[] derive(String input, byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec = new PBEKeySpec(input.toCharArray(), salt, 600000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } finally {
            spec.clearPassword();
        }
    }

    static String create(String input) throws GeneralSecurityException {
        if (!valid(input)) throw new IllegalArgumentException();
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        return "v1:" + Base64.getEncoder().encodeToString(salt) + ":"
                + Base64.getEncoder().encodeToString(derive(input, salt));
    }

    static boolean usable(String record) {
        if (record == null || !record.matches("v1:[A-Za-z0-9+/]{22}==:[A-Za-z0-9+/]{43}=")) return false;
        String[] fields = record.split(":");
        for (int i = 1; i <= 2; i++) {
            if (!fields[i].equals(Base64.getEncoder().encodeToString(Base64.getDecoder().decode(fields[i]))))
                return false;
        }
        return true;
    }

    static boolean matches(String input, String record) throws GeneralSecurityException {
        if (!valid(input) || !usable(record)) return false;
        String[] fields = record.split(":");
        return MessageDigest.isEqual(Base64.getDecoder().decode(fields[2]),
                derive(input, Base64.getDecoder().decode(fields[1])));
    }

    static long cooldown(int failures) {
        return failures >= 5 ? 60000L : 1000L;
    }
}
