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

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.registration.enabled=true")
class RosterHttpTest {
    private static final String PATH = "/internal/registration/read";
    private static final String OWNER = "b0".repeat(32);
    private static final String FIRST = "b1".repeat(32);
    private static final String SECOND = "b2".repeat(32);
    private static final String ADMIN = "ab".repeat(32);
    private static final int EVENT = 820034;

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.registration.service-token}")
    private String token;

    @Test
    void returnsOnlyActiveEntriesForTheOwningOrganizerOrAdministrator() {
        var query = Map.of("view", "roster", "eventId", EVENT);
        for (String actor : new String[]{OWNER, ADMIN}) {
            var response = read(actor, token, query);
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
            assertThat(response.getHeaders().getCacheControl()).contains("no-store");
            var body = response.getBody();
            assertThat(body.path("event").path("id").asInt()).isEqualTo(EVENT);
            assertThat(body.path("event").fieldNames()).toIterable()
                    .containsExactlyInAnyOrder("id", "title", "starts_at", "status");
            assertThat(body.path("rows")).extracting(row -> row.path("status").asText())
                    .containsExactly("confirmed", "waitlisted");
            assertThat(body.path("rows").get(0).fieldNames()).toIterable()
                    .containsExactlyInAnyOrder("name", "email", "status", "created_at");
        }
    }

    @Test
    void deniesOtherAttendeesAndOwnersWithoutRevealingExistenceOrPersonalData() {
        var requested = Map.of("view", "roster", "eventId", EVENT);
        var blocked = read(FIRST, token, requested);
        assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(blocked.getBody().toString()).isEqualTo("{\"result\":\"ACCESS_DENIED\"}");
        assertThat(read(OWNER, token, Map.of("view", "roster", "eventId", 820001)).getBody())
                .isEqualTo(blocked.getBody());
        assertThat(read(ADMIN, token, Map.of("view", "roster", "eventId", 829999)).getBody())
                .isEqualTo(blocked.getBody());
        assertThat(read(FIRST, token, Map.of("view", "roster-list", "page", 1)).getStatusCode())
                .isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(read("cc".repeat(32), token, requested).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(read(SECOND, token, Map.of("view", "mine", "viewerId", 810009)).getStatusCode())
                .isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(read("b4".repeat(32), token, Map.of("view", "mine")).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(read(OWNER, null, "{").getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(read("wrong", token, requested).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void readsOnlyTheCurrentAttendeesRegistrationsAndKeepsTheWaitlistPosition() {
        var result = read(SECOND, token, Map.of("view", "mine-for-event", "eventId", EVENT));
        assertThat(result.getStatusCode()).isEqualTo(HttpStatus.OK);
        var rows = result.getBody().path("rows");
        assertThat(rows.size()).isEqualTo(1);
        var row = rows.get(0);
        assertThat(row.path("account_id").asInt()).isEqualTo(810010);
        assertThat(row.path("position").asInt()).isEqualTo(1);
        assertThat(row.path("status").asText()).isEqualTo("waitlisted");
        assertThat(OffsetDateTime.parse(row.path("starts_at").asText())).isAfter(OffsetDateTime.now());
        var mine = read(FIRST, token, Map.of("view", "mine")).getBody().path("rows");
        assertThat(mine).anyMatch(entry -> entry.path("event_id").asInt() == EVENT);
        assertThat(mine).allMatch(entry -> entry.path("account_id").asInt() == 810009);
        assertThat(read(ADMIN, token, Map.of("view", "roster-list", "page", Integer.MAX_VALUE)).getBody().path("rows"))
                .isEmpty();
        assertThat(read(OWNER, token, Map.of("view", "wrong")).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    private ResponseEntity<JsonNode> read(String hash, String credential, Object payload) {
        if (payload instanceof Map<?, ?> fields) {
            var body = new HashMap<Object, Object>(fields);
            int id = switch (hash.substring(0, 2)) {
                case "ab" -> 810006;
                case "b0" -> 810008;
                case "b2" -> 810010;
                case "b4" -> 810012;
                default -> 810009;
            };
            body.putIfAbsent("viewerId", id);
            payload = body;
        }
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        return http.postForEntity(PATH, new HttpEntity<>(payload, headers), JsonNode.class);
    }
}
