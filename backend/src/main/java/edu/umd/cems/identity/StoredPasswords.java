package edu.umd.cems.identity;

import org.bouncycastle.crypto.generators.SCrypt;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.regex.Pattern;

final class StoredPasswords {
    static final String DUMMY = "$argon2id$v=19$m=19456,t=2,p=1$4ft9N3hrnEc7WTEKdO9SUQ$/pLo9UbBNT+64RPVTNfFxK5D0YQSgXDou5S/nx6VpM0";
    private static final Pattern LEGACY = Pattern.compile("[0-9a-f]{32}:[0-9a-f]{128}");
    private static final Pattern ARGON = Pattern.compile(
            "\\$argon2id\\$v=19\\$m=19456,t=2,p=1\\$[A-Za-z0-9+/]{22}\\$[A-Za-z0-9+/]{43}");
    private final Argon2PasswordEncoder encoder = new Argon2PasswordEncoder(16, 32, 1, 19_456, 2);

    String encode(String password) {
        return encoder.encode(password);
    }

    boolean needsUpgrade(String stored) {
        return LEGACY.matcher(stored).matches();
    }

    boolean matches(String password, String stored) {
        if (password.length() > 128) return false;
        if (ARGON.matcher(stored).matches()) return encoder.matches(password, stored);
        if (!needsUpgrade(stored)) return false;
        byte[] actual = SCrypt.generate(password.getBytes(StandardCharsets.UTF_8),
                stored.substring(0, 32).getBytes(StandardCharsets.UTF_8), 16_384, 8, 1, 64);
        return MessageDigest.isEqual(actual, HexFormat.of().parseHex(stored.substring(33)));
    }
}
