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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.events.enabled=true")
class EventManagementHttpTest {
    private static final String PATH = "/internal/events/manage";
    private static final String OWNER = "c0".repeat(32);
    private static final String OWNER_AT_LIMIT = "c1".repeat(32);
    private static final String OTHER_OWNER = "b0".repeat(32);
    private static final ZoneId EASTERN = ZoneId.of("America/New_York");

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.events.db-url}")
    private String url;
    @Value("${cems.events.db-password}")
    private String password;
    @Value("${cems.events.service-token}")
    private String token;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String ownerPassword;

    @Test
    void createsEditsAndSubmitsOnlyTheOrganizersOwnDraft() throws SQLException {
        int id = create(OWNER, "Original title");
        var update = Map.of("action", "save", "id", id, "draft", draft("Edited title", 3, nextDate()));
        assertResult(call(OTHER_OWNER, token, update), HttpStatus.FORBIDDEN, "NOT_OWNER");
        var submit = Map.of("action", "submit", "id", id);
        assertResult(call("b1".repeat(32), token, submit), HttpStatus.FORBIDDEN, "ACCESS_DENIED");
        assertResult(call(OWNER, token, update), HttpStatus.OK, "SAVED");
        assertResult(call(OWNER, token, submit), HttpStatus.OK, "SUBMITTED");
        assertResult(call(OWNER, token, submit), HttpStatus.BAD_REQUEST, "SUBMISSION_CLOSED");
        assertResult(call(OWNER, token, update), HttpStatus.BAD_REQUEST, "DRAFT_CLOSED");
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var q = db.prepareStatement("select owner_id,title,status,capacity,submitted_at from events where id=?")) {
            q.setInt(1, id);
            try (var rows = q.executeQuery()) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt("owner_id")).isEqualTo(810013);
                assertThat(rows.getString("title")).isEqualTo("Edited title");
                assertThat(rows.getString("status")).isEqualTo("pending");
                assertThat(rows.getInt("capacity")).isEqualTo(3);
                assertThat(rows.getObject("submitted_at")).isNotNull();
            }
        }
    }

    @Test
    void serializesConcurrentSubmissionsAtTheOwnersPendingLimit() throws Exception {
        int first = create(OWNER_AT_LIMIT, "Competing draft 1");
        int second = create(OWNER_AT_LIMIT, "Competing draft 2");
        var one = CompletableFuture.supplyAsync(() -> call(OWNER_AT_LIMIT, token, Map.of("action", "submit", "id", first)));
        var two = CompletableFuture.supplyAsync(() -> call(OWNER_AT_LIMIT, token, Map.of("action", "submit", "id", second)));
        var decisions = new String[]{
                one.get(5, TimeUnit.SECONDS).getBody().path("result").asText(),
                two.get(5, TimeUnit.SECONDS).getBody().path("result").asText()
        };
        assertThat(decisions).containsExactlyInAnyOrder("SUBMITTED", "PENDING_LIMIT");
    }

    @Test
    void rejectsVenueOverflowAndNonexistentEasternTimes() {
        assertResult(call(OWNER, token, Map.of("action", "save", "draft", draft("Over capacity", 21, nextDate()))),
                HttpStatus.BAD_REQUEST, "BAD_CAPACITY");
        var daylightChange = LocalDate.of(LocalDate.now(EASTERN).getYear() + 1, 3, 8)
                .with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).toString();
        var draft = new java.util.HashMap<>(draft("Invalid time", 2, daylightChange));
        draft.put("starts", daylightChange + "T02:30");
        draft.put("ends", daylightChange + "T05:00");
        draft.put("deadline", daylightChange + "T01:30");
        assertResult(call(OWNER, token, Map.of("action", "save", "draft", draft)),
                HttpStatus.BAD_REQUEST, "INVALID_DATES");
        draft = new java.util.HashMap<>(draft("Invalid title", 2, nextDate()));
        draft.put("title", Map.of("value", "Not a string"));
        assertResult(call(OWNER, token, Map.of("action", "save", "draft", draft)),
                HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        assertResult(call(OWNER, token, Map.of("action", "submit", "id", 829999)),
                HttpStatus.NOT_FOUND, "NOT_FOUND");
        assertResult(call(OWNER, token, Map.of("action", "save")), HttpStatus.BAD_REQUEST, "INVALID_REQUEST");
        assertResult(call("cc".repeat(32), token, Map.of("action", "submit", "id", 829999)),
                HttpStatus.UNAUTHORIZED, "SESSION_ENDED");
        assertThat(call(OWNER, null, "{").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call("invalid", token, Map.of("action", "submit", "id", 829999)).getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void keepsCredentialsAndUnrestrictedEventWritesAwayFromTheDatabaseLogin() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_event", password);
             var s = db.createStatement()) {
            for (String sql : new String[]{
                    "select token_hash from public.sessions where false",
                    "select password_hash from public.accounts where false",
                    "update public.events set status = 'published' where false"
            }) {
                assertThatThrownBy(() -> s.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private static String nextDate() {
        return LocalDate.now(EASTERN).plusDays(2).toString();
    }

    private static Map<String, Object> draft(String title, int capacity, String date) {
        return Map.of("title", title, "description", "Test event", "category", "Academic", "host", "Workshop",
                "venue", 810001, "capacity", capacity, "starts", date + "T17:00",
                "ends", date + "T18:00", "deadline", date + "T16:00");
    }

    private int create(String hash, String title) {
        return assertResult(call(hash, token, Map.of("action", "save", "draft", draft(title, 2, nextDate()))),
                HttpStatus.OK, "SAVED").path("id").asInt();
    }

    private ResponseEntity<JsonNode> call(String hash, String credential, Object payload) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        return http.postForEntity(PATH, new HttpEntity<>(payload, headers), JsonNode.class);
    }

    private static JsonNode assertResult(ResponseEntity<JsonNode> response, HttpStatus status, String name) {
        assertThat(response.getStatusCode()).isEqualTo(status);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(name);
        return response.getBody();
    }
}
