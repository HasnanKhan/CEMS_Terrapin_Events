package edu.umd.cems.identity;

import com.fasterxml.jackson.annotation.JsonInclude;
import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

@Service
@ConditionalOnProperty(name = "cems.auth.enabled", havingValue = "true")
class AuthenticationService {
    private static final Pattern EMAIL = Pattern.compile("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@umd\\.edu");
    private static final Pattern LETTER = Pattern.compile("[A-Za-z]");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");
    private static final Pattern SESSION_DIGEST = Pattern.compile("[0-9a-f]{64}");
    private final RestrictedPostgres database;
    private final TransactionTemplate transactions;
    private final StoredPasswords passwords = new StoredPasswords();
    private final SecureRandom random = new SecureRandom();
    private final boolean signupEnabled;

    AuthenticationService(@Value("${cems.auth.db-url}") String url,
            @Value("${cems.auth.db-password}") String databasePassword,
            @Value("${cems.auth.signup-enabled}") String signupEnabled) {
        database = new RestrictedPostgres(url, "terrapin_auth", databasePassword);
        transactions = new TransactionTemplate(new JdbcTransactionManager(database.jdbc().getDataSource()));
        transactions.setTimeout(5);
        this.signupEnabled = "true".equals(signupEnabled);
    }

    Result execute(Request request, String sourceIp) {
        if (request.action() == null) return failure(Outcome.INVALID_REQUEST);
        return switch (request.action()) {
            case "signup" -> signup(request);
            case "login" -> login(request, sourceIp);
            case "logout" -> logout(request.sessionHash());
            default -> failure(Outcome.INVALID_REQUEST);
        };
    }

    private Result signup(Request request) {
        if (!signupEnabled) return failure(Outcome.SIGNUP_DISABLED);
        String email = normalizedEmail(request.email());
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) return failure(Outcome.BAD_EMAIL);
        String password = request.password();
        if (password == null || password.length() < 12 || password.length() > 128
                || !LETTER.matcher(password).find() || !DIGIT.matcher(password).find()) return failure(Outcome.BAD_PASSWORD);
        String name = request.name() == null ? "" : request.name().strip();
        if (name.isEmpty() || name.length() > 100 || name.indexOf('\0') >= 0) return failure(Outcome.BAD_NAME);

        boolean created = Boolean.TRUE.equals(database.jdbc().queryForObject(
                "select cems_auth.register_account(?, ?, ?)", Boolean.class, name, email, passwords.encode(password)));
        return failure(created ? Outcome.CREATED : Outcome.DUPLICATE_EMAIL);
    }

    private Result login(Request request, String sourceIp) {
        String email = normalizedEmail(request.email());
        if (email.length() > 254 || email.indexOf('\0') >= 0 || request.password() == null) {
            return failure(Outcome.INVALID_REQUEST);
        }
        return transactions.execute(transaction -> {
            var account = database.jdbc().query("select * from cems_auth.lock_login_account(?)",
                    (row, index) -> new Account(row.getInt("id"), row.getString("password_hash"),
                            row.getBoolean("active"), row.getBoolean("locked")), email).stream().findFirst().orElse(null);
            if (account != null && account.locked()) return denied(account.id(), sourceIp);
            boolean matches = passwords.matches(request.password(), account == null ? StoredPasswords.DUMMY : account.hash());
            if (account == null || !account.active() || !matches) return denied(account == null ? null : account.id(), sourceIp);

            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String sessionToken = HexFormat.of().formatHex(bytes);
            String upgraded = passwords.needsUpgrade(account.hash()) ? passwords.encode(request.password()) : null;
            var opened = database.jdbc().queryForObject("""
                    select cems_auth.open_session(?, ?, ?, cast(? as inet))
                    """, Boolean.class, account.id(), digest(sessionToken), upgraded, sourceIp);
            if (!Boolean.TRUE.equals(opened)) return denied(account.id(), sourceIp);
            return new Result(Outcome.SIGNED_IN, sessionToken);
        });
    }

    private Result denied(Integer accountId, String sourceIp) {
        String outcome = database.jdbc().queryForObject("select cems_auth.deny_login(?, cast(? as inet))",
                String.class, accountId, sourceIp);
        return failure("locked".equals(outcome) ? Outcome.LOCKED : Outcome.INCORRECT_CREDENTIALS);
    }

    private Result logout(String hash) {
        if (hash == null || !SESSION_DIGEST.matcher(hash).matches()) return failure(Outcome.INVALID_REQUEST);
        database.jdbc().queryForObject("select cems_auth.close_session(?)::text", String.class, hash);
        return failure(Outcome.SIGNED_OUT);
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static String normalizedEmail(String email) {
        return email == null ? "" : email.strip().toLowerCase(Locale.ROOT);
    }

    private static Result failure(Outcome outcome) {
        return new Result(outcome, null);
    }

    @PreDestroy
    void close() {
        database.close();
    }

    private record Account(int id, String hash, boolean active, boolean locked) {}

    record Request(String action, String email, String name, String password, String sessionHash) {
        @Override public String toString() {
            return "Authentication request";
        }
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Result(Outcome result, String token) {
        HttpStatus httpStatus() {
            return switch (result) {
                case SIGNED_IN, SIGNED_OUT -> HttpStatus.OK;
                case CREATED -> HttpStatus.CREATED;
                case INCORRECT_CREDENTIALS, LOCKED -> HttpStatus.UNAUTHORIZED;
                case DUPLICATE_EMAIL -> HttpStatus.CONFLICT;
                case SIGNUP_DISABLED -> HttpStatus.FORBIDDEN;
                default -> HttpStatus.BAD_REQUEST;
            };
        }

        @Override public String toString() {
            return "Authentication result: " + result;
        }
    }

    enum Outcome {
        CREATED, SIGNED_IN, SIGNED_OUT, INCORRECT_CREDENTIALS, LOCKED,
        DUPLICATE_EMAIL, SIGNUP_DISABLED, BAD_EMAIL, BAD_PASSWORD, BAD_NAME, INVALID_REQUEST
    }
}
