package edu.umd.cems;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = {"cems.auth.enabled=true", "cems.session.enabled=true"})
class AuthenticationHttpTest {
    private static final String PATH = "/internal/auth/session";
    @Autowired private TestRestTemplate http;
    @Value("${cems.auth.service-token}") private String token;
    @Value("${cems.session.service-token}") private String sessionServiceToken;
    @Value("${cems.auth.db-url}") private String url;
    @Value("${cems.auth.db-password}") private String password;
    @Value("${CEMS_TEST_DB_OWNER_USER}") private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}") private String ownerPassword;

    @Test
    void acceptsNodePasswordsAndCreatesAResolvableRevocableSession() throws Exception {
        var login = login(" EXISTING-ARGON@UMD.EDU ", "Märchen🐢Password21");
        assertThat(send(PATH, null, login, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(send(PATH, "a0".repeat(32), login, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var response = send(PATH, token, login, "192.0.2.1");
        String session = result(response, HttpStatus.OK, "SIGNED_IN").path("token").asText();
        assertThat(session).matches("[0-9a-f]{64}");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(session.getBytes(StandardCharsets.US_ASCII)));
        var active = resolve(digest);
        assertThat(active.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(active.getBody().path("id").asInt()).isEqualTo(810020);
        var logout = Map.of("action", "logout", "sessionHash", digest);
        result(send(PATH, token, logout, null), HttpStatus.OK, "SIGNED_OUT");
        result(send(PATH, token, logout, null), HttpStatus.OK, "SIGNED_OUT");
        assertThat(resolve(digest).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var query = db.createStatement();
             var logged = query.executeQuery("select source_ip from audit_entries where actor_id=810020 and action='login'")) {
            assertThat(logged.next()).isTrue();
            assertThat(logged.getString(1)).isEqualTo("192.0.2.1");
        }
    }

    @Test
    void upgradesLegacyScryptAndPreservesLockoutAndInactiveAccountChecks() throws Exception {
        var good = login("existing-scrypt@umd.edu", "LegacyPassword2026");
        result(send(PATH, token, good, null), HttpStatus.OK, "SIGNED_IN");
        result(send(PATH, token, good, null), HttpStatus.OK, "SIGNED_IN");
        var bad = login("existing-scrypt@umd.edu", "SomeWrongPassword123");
        for (int attempt = 0; attempt < 5; attempt++) {
            result(send(PATH, token, bad, null), HttpStatus.UNAUTHORIZED, "INCORRECT_CREDENTIALS");
        }
        result(send(PATH, token, good, null), HttpStatus.UNAUTHORIZED, "LOCKED");
        result(send(PATH, token, login("missing-auth-test@umd.edu", "SomeWrongPassword123"), null),
                HttpStatus.UNAUTHORIZED, "INCORRECT_CREDENTIALS");
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var query = db.createStatement()) {
            try (var account = query.executeQuery("select password_hash, failed from accounts where id=810021")) {
                assertThat(account.next()).isTrue();
                assertThat(account.getString(1)).startsWith("$argon2id$v=19$m=19456,t=2,p=1$");
                assertThat(account.getInt(2)).isEqualTo(5);
            }
            query.executeUpdate("update accounts set active=false, failed=0, locked_until=null where id=810021");
        }
        result(send(PATH, token, good, null), HttpStatus.UNAUTHORIZED, "INCORRECT_CREDENTIALS");
    }

    @Test
    void validatesSignupAndLimitsTheAuthenticationDatabaseRole() throws Exception {
        var signup = Map.of("action", "signup", "name", "Spring Signup", "email", " Spring-Auth-Test@umd.edu ",
                "password", "NewPassword2026");
        result(send(PATH, token, signup, null), HttpStatus.CREATED, "CREATED");
        result(send(PATH, token, signup, null), HttpStatus.CONFLICT, "DUPLICATE_EMAIL");
        result(send(PATH, token, login("spring-auth-test@umd.edu", "NewPassword2026"), null),
                HttpStatus.OK, "SIGNED_IN");
        result(send(PATH, token, Map.of("action", "signup", "email", "fixture@example.com"), null),
                HttpStatus.BAD_REQUEST, "BAD_EMAIL");
        result(send(PATH, token, Map.of("action", "signup", "email", "fixture@umd.edu", "password", "weak"), null),
                HttpStatus.BAD_REQUEST, "BAD_PASSWORD");
        result(send(PATH, token, Map.of("action", "signup", "email", "fixture@umd.edu", "password", "NewPassword2026"), null),
                HttpStatus.BAD_REQUEST, "BAD_NAME");
        result(send(PATH, token, Map.of("action", "logout", "sessionHash", "invalid"), null),
                HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        try (var db = DriverManager.getConnection(url, "terrapin_auth", password);
             var query = db.createStatement()) {
            for (String sql : new String[]{"select password_hash from public.accounts", "select token_hash from public.sessions",
                    "update public.accounts set roles=array['system_admin'] where false"}) {
                assertThatThrownBy(() -> query.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private static Map<String, String> login(String email, String password) {
        return Map.of("action", "login", "email", email, "password", password);
    }

    private ResponseEntity<JsonNode> send(String path, String bearer, Object request, String sourceIp) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        if (sourceIp != null) headers.set("X-CEMS-Source-IP", sourceIp);
        return http.postForEntity(path, new HttpEntity<>(request, headers), JsonNode.class);
    }

    private ResponseEntity<JsonNode> resolve(String digest) {
        var headers = new HttpHeaders();
        headers.setBearerAuth(sessionServiceToken);
        headers.set("X-CEMS-Session-Hash", digest);
        return http.postForEntity("/internal/session/resolve", new HttpEntity<>(headers), JsonNode.class);
    }

    private static JsonNode result(ResponseEntity<JsonNode> response, HttpStatus status, String outcome) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(outcome);
        return response.getBody();
    }
}
