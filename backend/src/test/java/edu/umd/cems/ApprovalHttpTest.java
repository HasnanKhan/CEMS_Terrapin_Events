package edu.umd.cems;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.approval.enabled=true")
class ApprovalHttpTest {
    private static final String ADMIN = "ab".repeat(32);

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.approval.db-url}")
    private String url;
    @Value("${cems.approval.db-password}")
    private String approvalPassword;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String ownerPassword;
    @Value("${cems.approval.service-token}")
    private String token;

    @Test
    void publishesOnceAndNotifiesTheOrganizerWithOneAuditRecord() throws SQLException {
        int event = 820021;
        assertThat(http.getForEntity("/api/events/" + event, String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        var response = decide(event, ADMIN, token, "approve");
        assertResult(response, HttpStatus.OK, "PUBLISHED");
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertResult(decide(event, ADMIN, token, "approve"), HttpStatus.CONFLICT, "APPROVAL_CLOSED");
        assertThat(http.getForEntity("/api/events/" + event, JsonNode.class).getBody().path("id").asInt()).isEqualTo(event);
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.prepareStatement("""
                     select actor_id, action, outcome, source_ip from audit_entries where target = ?
                     """)) {
            statement.setString(1, Integer.toString(event));
            try (var rows = statement.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt("actor_id")).isEqualTo(810006);
                assertThat(rows.getString("action")).isEqualTo("event_approval");
                assertThat(rows.getString("outcome")).isEqualTo("success");
                assertThat(rows.getString("source_ip")).isEqualTo("2001:db8::1");
                assertThat(rows.next()).isFalse();
            }
            try (var notices = db.prepareStatement("select account_id, kind, message from notifications where event_id = ?")) {
                notices.setInt(1, event);
                try (var rows = notices.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getInt("account_id")).isEqualTo(810001);
                    assertThat(rows.getString("kind")).isEqualTo("approved");
                    assertThat(rows.getString("message")).isEqualTo("Your event Approval fixture 1 was approved and published.");
                    assertThat(rows.next()).isFalse();
                }
            }
        }
    }

    @Test
    void requiresServiceAuthenticationAndACurrentAdministratorSession() {
        for (String credential : new String[]{null, "ff".repeat(32)}) {
            var denied = decide(820022, ADMIN, credential, "approve");
            assertThat(denied.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(denied.getBody()).isNull();
        }
        assertResult(decide(820022, "aa".repeat(32), token, "approve"), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        for (String hash : new String[]{"cc", "dd", "ff"}) {
            assertResult(decide(820022, hash.repeat(32), token, "approve"), HttpStatus.UNAUTHORIZED, "SESSION_ENDED");
        }
        assertResult(decide(820022, "ee".repeat(32), token, "approve"), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        assertThat(http.getForEntity("/api/events/820022", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(http.getForEntity("/api/events/820022/decision", String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(decide(0, ADMIN, token, "approve").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(decide(820022, "invalid", token, "approve").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(decide(820022, ADMIN, token, "reject").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        assertThat(http.postForEntity("/api/events/820022/decision", new HttpEntity<>("{", headers), String.class)
                .getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void rejectsAnUnknownEventAPastStartAClosedDeadlineAndADraft() {
        assertResult(decide(829999, ADMIN, token, "approve"), HttpStatus.NOT_FOUND, "EVENT_NOT_FOUND");
        assertResult(decide(820023, ADMIN, token, "approve"), HttpStatus.CONFLICT, "EVENT_STARTED");
        for (int event : new int[]{820024, 820025}) {
            assertResult(decide(event, ADMIN, token, "approve"), HttpStatus.CONFLICT, "APPROVAL_CLOSED");
        }
    }

    @Test
    void failsWithoutPublishingIfTheSessionIsRevokedWhileWaitingForTheEvent() throws Exception {
        String raceSession = "ac".repeat(32);
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement()) {
            db.setAutoCommit(false);
            statement.execute("select id from events where id = 820026 for update");
            var approval = CompletableFuture.supplyAsync(() -> decide(820026, raceSession, token, "approve"));
            long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (true) {
                statement.execute("select pg_stat_clear_snapshot()");
                try (var rows = statement.executeQuery("""
                        select exists (select 1 from pg_stat_activity
                          where usename = 'terrapin_approval' and pg_backend_pid() = any(pg_blocking_pids(pid)))
                        """)) {
                    rows.next();
                    if (rows.getBoolean(1)) break;
                }
                assertThat(System.nanoTime()).isLessThan(timeout);
                Thread.sleep(10);
            }
            try (var revoke = db.prepareStatement("delete from sessions where token_hash = ?")) {
                revoke.setString(1, raceSession);
                assertThat(revoke.executeUpdate()).isEqualTo(1);
            }
            db.commit();
            assertResult(approval.get(5, TimeUnit.SECONDS), HttpStatus.UNAUTHORIZED, "SESSION_ENDED");
        }
        assertThat(http.getForEntity("/api/events/820026", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void rollsBackPublicationIfItsAuditRecordFails() throws SQLException {
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement()) {
            statement.execute("alter table audit_entries add constraint test_approval_audit_failure check (target <> '820027')");
            try {
                assertThat(decide(820027, ADMIN, token, "approve").getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                assertThat(http.getForEntity("/api/events/820027", String.class).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
            } finally {
                statement.execute("alter table audit_entries drop constraint test_approval_audit_failure");
            }
        }
    }

    @Test
    void limitsTheDatabaseLoginToApprovalData() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_approval", approvalPassword);
             var statement = db.createStatement()) {
            for (String sql : new String[]{
                    "select password_hash from public.accounts where false",
                    "select token_hash from public.sessions where false",
                    "select * from public.registrations where false",
                    "select * from public.audit_entries where false",
                    "insert into public.audit_entries(action, outcome) values ('event_approval', 'success')",
                    "update public.events set status = 'published' where false",
                    "update public.events set title = '' where false",
                    "delete from public.events where false"
            }) {
                assertThatThrownBy(() -> statement.execute(sql))
                        .isInstanceOfSatisfying(SQLException.class, error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private ResponseEntity<JsonNode> decide(int event, String hash, String credential, String decision) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        headers.set("X-CEMS-Source-IP", "2001:db8::1");
        return http.exchange("/api/events/{id}/decision", HttpMethod.POST,
                new HttpEntity<>("{\"decision\":\"" + decision + "\"}", headers), JsonNode.class, event);
    }

    private static void assertResult(ResponseEntity<JsonNode> response, HttpStatus status, String result) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(result);
    }
}
