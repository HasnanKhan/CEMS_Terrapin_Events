package edu.umd.cems;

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
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.audit.enabled=true")
class IngressAuditHttpTest {
    @Autowired private TestRestTemplate http;
    @Value("${cems.audit.service-token}") private String token;
    @Value("${cems.audit.db-url}") private String url;
    @Value("${cems.audit.db-password}") private String password;
    @Value("${CEMS_TEST_DB_OWNER_USER}") private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}") private String ownerPassword;

    @Test
    void attributesOnlyTheMatchingActiveSessionAndPreservesSourceIp() throws Exception {
        String target = Integer.toString(ThreadLocalRandom.current().nextInt(1_900_000_000, 2_000_000_000));
        var entry = Map.of("actorId", 810022, "action", "roster_view", "target", target, "outcome", "denied");
        assertThat(send(entry, "c2".repeat(32), "2001:0db8::42", token).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(send(entry, "ab".repeat(32), null, token).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(send(entry, "c3".repeat(32), null, token).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.prepareStatement("""
                     select actor_id, source_ip, outcome from public.audit_entries where target=? order by id
                     """)) {
            statement.setString(1, target);
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getObject("actor_id")).isEqualTo(810022);
                assertThat(rows.getString("source_ip")).isEqualTo("2001:0db8::42");
                assertThat(rows.getString("outcome")).isEqualTo("denied");
                for (int index = 0; index < 2; index++) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getObject("actor_id")).isNull();
                }
                assertThat(rows.next()).isFalse();
            }
        }
    }

    @Test
    void limitsTheCallerToIngressAuditEntries() throws SQLException {
        var entry = Map.of("action", "page_view", "target", "accounts", "outcome", "denied");
        assertThat(send(entry, null, null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(send(entry, null, "300.0.0.1", token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(send(Map.of("action", "event_approval", "outcome", "success"), null, null, token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(send(Map.of("action", "login", "outcome", "invalid"), null, null, token).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(send(Map.of("action", "login", "target", "freeform", "outcome", "invalid"), null, null, token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(send(Map.of("action", "unknown_action", "outcome", "denied"), null, null, token).getStatusCode())
                .isEqualTo(HttpStatus.NO_CONTENT);
        assertThat(send(Map.of("action", "unknown_action", "target", "42", "outcome", "denied"), null, null, token).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
        try (var db = DriverManager.getConnection(url, "terrapin_audit", password);
             var query = db.createStatement()) {
            for (String sql : new String[]{"select * from public.audit_entries", "select token_hash from public.sessions",
                    "delete from public.audit_entries where false"}) {
                assertThatThrownBy(() -> query.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private ResponseEntity<Void> send(Object payload, String hash, String ip, String credential) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        if (hash != null) headers.set("X-CEMS-Session-Hash", hash);
        if (ip != null) headers.set("X-CEMS-Source-IP", ip);
        return http.postForEntity("/internal/audit/ingress", new HttpEntity<>(payload, headers), Void.class);
    }
}
