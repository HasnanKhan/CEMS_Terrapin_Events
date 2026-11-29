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
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.registration.enabled=true")
class RegistrationHttpTest {
    private static final String PATH = "/internal/registration/seat-change";
    private static final String ORGANIZER = "b0".repeat(32);
    private static final String FIRST = "b1".repeat(32);
    private static final String SECOND = "b2".repeat(32);
    private static final String THIRD = "b3".repeat(32);

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.registration.service-token}")
    private String token;
    @Value("${cems.registration.db-url}")
    private String url;
    @Value("${cems.registration.db-password}")
    private String registrationPassword;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String ownerPassword;

    @Test
    void cancelsAndPromotesTheNextInLineWhilePreservingHistoryAndInbox() throws SQLException {
        int event = 820028;
        int seat = result(change(FIRST, "register", event), HttpStatus.CREATED, "CONFIRMED").path("id").asInt();
        var waiting = result(change(SECOND, "register", event), HttpStatus.CREATED, "WAITLISTED");
        assertThat(waiting.path("position").asInt()).isEqualTo(1);
        assertThat(result(change(ORGANIZER, "register", event), HttpStatus.CREATED, "WAITLISTED").path("position").asInt())
                .isEqualTo(2);
        result(change(FIRST, "register", event), HttpStatus.CONFLICT, "DUPLICATE_REGISTRATION");
        result(change(SECOND, "cancel", seat), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(change(FIRST, "cancel", seat), HttpStatus.OK, "CANCELLED");
        result(change(FIRST, "cancel", seat), HttpStatus.CONFLICT, "NO_ACTIVE_REGISTRATION");
        result(post(SECOND, token, Map.of("action", "cancel", "id", waiting.path("id").asInt(), "expectedStatus", "waitlisted")),
                HttpStatus.CONFLICT, "STATE_CHANGED");
        var rejoined = result(change(FIRST, "register", event), HttpStatus.CREATED, "WAITLISTED");
        assertThat(rejoined.path("id").asInt()).isNotEqualTo(seat);
        result(change(FIRST, "cancel", rejoined.path("id").asInt()), HttpStatus.OK, "LEFT_WAITLIST");

        assertThat(count("select count(*) from registrations where event_id=820028 and status='cancelled' and cancelled_at is not null"))
                .isEqualTo(2);
        assertThat(count("select count(*) from notifications where event_id=820028 and kind='promoted' and account_id=810010"))
                .isEqualTo(1);
        assertThat(count("select count(*) from registrations where event_id=820028 and status='waitlisted' and account_id=810008"))
                .isEqualTo(1);
    }

    @Test
    void enforcesOwnerAndVenueCapacityAndPromotesAfterAnIncrease() throws SQLException {
        int event = 820029;
        result(change(FIRST, "register", event), HttpStatus.CREATED, "CONFIRMED");
        result(change(SECOND, "register", event), HttpStatus.CREATED, "WAITLISTED");
        result(post(FIRST, token, Map.of("action", "capacity", "id", event, "capacity", 2)),
                HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(post(ORGANIZER, token, Map.of("action", "capacity", "id", event, "capacity", 21)),
                HttpStatus.BAD_REQUEST, "BAD_CAPACITY");
        result(post(ORGANIZER, token, Map.of("action", "capacity", "id", event, "capacity", 2)),
                HttpStatus.OK, "CAPACITY_UPDATED");
        result(post(ORGANIZER, token, Map.of("action", "capacity", "id", event, "capacity", 1)),
                HttpStatus.BAD_REQUEST, "BAD_CAPACITY");
        assertThat(count("select count(*) from registrations where event_id=820029 and status='confirmed'")).isEqualTo(2);
        assertThat(count("select count(*) from notifications where event_id=820029 and kind='promoted'")).isEqualTo(1);
    }

    @Test
    void enforcesAuthenticationAndRejectsInvalidOrClosedOperations() throws SQLException {
        var json = Map.of("action", "register", "id", 820030);
        assertThat(post(FIRST, null, "{").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post(FIRST, "cc".repeat(32), json).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(post("bad-digest", token, json).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(http.getForEntity(PATH, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        result(post("cc".repeat(32), token, json), HttpStatus.UNAUTHORIZED, "SESSION_ENDED");
        result(change("b4".repeat(32), "register", 820028), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        result(change(FIRST, "bogus", 820030), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        result(change(FIRST, "register", 829999), HttpStatus.NOT_FOUND, "EVENT_MISSING");
        result(change(FIRST, "cancel", Integer.MAX_VALUE), HttpStatus.NOT_FOUND, "REGISTRATION_MISSING");
        result(change(FIRST, "register", 820030), HttpStatus.UNPROCESSABLE_ENTITY, "REGISTRATION_CLOSED");
        int id = count("select id from registrations where event_id=820031 and account_id=810009");
        result(change(FIRST, "cancel", id), HttpStatus.UNPROCESSABLE_ENTITY, "CANCELLATION_CLOSED");
        result(post(ORGANIZER, token, Map.of("action", "capacity", "id", 820031, "capacity", 2)),
                HttpStatus.BAD_REQUEST, "EVENT_STARTED");
    }

    @Test
    void rollsBackTheSeatWhenInboxInsertionFails() throws SQLException {
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement()) {
            statement.execute("alter table notifications add constraint test_seat_inbox_failure check (event_id <> 820032)");
            try {
                assertThat(change(FIRST, "register", 820032).getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                assertThat(count("select count(*) from registrations where event_id=820032")).isZero();
            } finally {
                statement.execute("alter table notifications drop constraint test_seat_inbox_failure");
            }
        }
    }

    @Test
    void rechecksTheSessionAfterWaitingOnTheSeatLock() throws Exception {
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement()) {
            db.setAutoCommit(false);
            statement.execute("select id from events where id = 820033 for update");
            var pending = CompletableFuture.supplyAsync(() -> change(THIRD, "register", 820033));
            long timeout = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            while (true) {
                statement.execute("select pg_stat_clear_snapshot()");
                try (var rows = statement.executeQuery("""
                        select exists (select 1 from pg_stat_activity
                          where usename = 'terrapin_registration' and pg_backend_pid() = any(pg_blocking_pids(pid)))
                        """)) {
                    rows.next();
                    if (rows.getBoolean(1)) break;
                }
                assertThat(System.nanoTime()).isLessThan(timeout);
                Thread.sleep(10);
            }
            try (var revoke = db.prepareStatement("delete from sessions where token_hash = ?")) {
                revoke.setString(1, THIRD);
                assertThat(revoke.executeUpdate()).isEqualTo(1);
            }
            db.commit();
            result(pending.get(5, TimeUnit.SECONDS), HttpStatus.UNAUTHORIZED, "SESSION_ENDED");
        }
        assertThat(count("select count(*) from registrations where event_id=820033")).isZero();
    }

    @Test
    void grantsOnlyTheGuardedSeatOperationToTheDatabaseLogin() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_registration", registrationPassword);
             var statement = db.createStatement()) {
            for (String sql : new String[]{
                    "select token_hash from public.sessions where false",
                    "select * from public.accounts where false",
                    "update public.registrations set status='confirmed' where false",
                    "insert into public.notifications(account_id, event_id, kind, message) values (0, 0, 'x', 'x')",
                    "select cems_registration.promote_waiting(820028, 1, 'bypass')"
            }) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private ResponseEntity<JsonNode> change(String hash, String action, int id) {
        return post(hash, token, Map.of("action", action, "id", id));
    }

    private ResponseEntity<JsonNode> post(String hash, String credential, Object payload) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        return http.postForEntity(PATH, new HttpEntity<>(payload, headers), JsonNode.class);
    }

    private int count(String sql) throws SQLException {
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement();
             var rows = statement.executeQuery(sql)) {
            assertThat(rows.next()).isTrue();
            return rows.getInt(1);
        }
    }

    private static JsonNode result(ResponseEntity<JsonNode> response, HttpStatus status, String outcome) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(outcome);
        return response.getBody();
    }
}
