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

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.accounts.enabled=true")
class AccountAdministrationHttpTest {
    private static final String PATH = "/internal/accounts/administration";
    private static final String FIRST = "e0".repeat(32);
    private static final String SECOND = "e1".repeat(32);
    private static final String ATTENDEE = "e2".repeat(32);

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.accounts.service-token}")
    private String token;
    @Value("${cems.accounts.db-url}")
    private String url;
    @Value("${cems.accounts.db-password}")
    private String password;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String ownerPassword;

    @Test
    void authorizesDirectoryAndUpdatesRevokesSessionsAndProtectsTheLastAdministrator() throws Exception {
        var directory = Map.of("action", "list", "viewerId", 810017);
        var list = result(call(FIRST, token, directory), HttpStatus.OK, "OK").path("rows");
        assertThat(list).anyMatch(account -> account.path("id").asInt() == 810019);
        assertThat(list.get(0).fieldNames()).toIterable().containsExactlyInAnyOrder("id", "name", "email", "roles", "active");
        assertThat(call(FIRST, null, directory).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        result(call(ATTENDEE, token, directory), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(call(ATTENDEE, token, Map.of("action", "list", "viewerId", 810019)),
                HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(call(ATTENDEE, token, update(810019, 810017, false, List.of())),
                HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(call(FIRST, token, update(810017, 810019, true, List.of("unlisted"))),
                HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        result(call(FIRST, token, update(810017, 829999, true, List.of())), HttpStatus.NOT_FOUND, "NOT_FOUND");
        result(call(FIRST, token, update(810017, 810019, false, List.of("organizer"))), HttpStatus.OK, "UPDATED");

        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement();
             var rows = statement.executeQuery("""
                     select a.active, array_to_string(a.roles, ','),
                       (select count(*) from sessions where account_id=a.id),
                       (select count(*) from audit_entries where target='810019' and outcome='success')
                     from accounts a where a.id=810019
                     """)) {
            assertThat(rows.next()).isTrue();
            assertThat(rows.getBoolean(1)).isFalse();
            assertThat(rows.getString(2)).isEqualTo("attendee,organizer");
            assertThat(rows.getInt(3)).isZero();
            assertThat(rows.getInt(4)).isEqualTo(2);
        }
        result(call(ATTENDEE, token, update(810019, 810017, false, List.of())),
                HttpStatus.UNAUTHORIZED, "SESSION_ENDED");

        var first = CompletableFuture.supplyAsync(() -> call(FIRST, token, update(810017, 810017, true, List.of())));
        var second = CompletableFuture.supplyAsync(() -> call(SECOND, token, update(810018, 810018, true, List.of())));
        var decisions = new String[]{
                first.get(5, TimeUnit.SECONDS).getBody().path("result").asText(),
                second.get(5, TimeUnit.SECONDS).getBody().path("result").asText()
        };
        assertThat(decisions).containsExactlyInAnyOrder("UPDATED", "LAST_ADMIN");
    }

    @Test
    void protectsUserCredentialsAndAllDirectAccountWrites() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_account_admin", password);
             var statement = db.createStatement()) {
            for (String sql : new String[]{
                    "select password_hash from public.accounts where false",
                    "select token_hash from public.sessions where false",
                    "update public.accounts set active=true where false"
            }) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private static Map<String, Object> update(int viewer, int id, boolean active, List<String> roles) {
        return Map.of("action", "update", "viewerId", viewer, "id", id, "active", active, "roles", roles);
    }

    private ResponseEntity<JsonNode> call(String hash, String credential, Object payload) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        return http.postForEntity(PATH, new HttpEntity<>(payload, headers), JsonNode.class);
    }

    private static JsonNode result(ResponseEntity<JsonNode> response, HttpStatus status, String outcome) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(outcome);
        return response.getBody();
    }
}
