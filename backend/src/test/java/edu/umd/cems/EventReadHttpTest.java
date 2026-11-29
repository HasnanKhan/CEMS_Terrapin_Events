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
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.events.enabled=true")
class EventReadHttpTest {
    private static final String OWNER = "c2".repeat(32);
    private static final String ADMIN = "ab".repeat(32);
    private static final int ORGANIZER_ID = 810022;
    private static final int ADMIN_ID = 810006;
    @Autowired private TestRestTemplate http;
    @Value("${cems.events.service-token}") private String token;

    @Test
    void enforcesPublicOwnerAndPendingAdministratorVisibility() {
        assertThat(call("detail", 820001, null, null, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(call("detail", 820001, null, "incorrect", token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var published = result(read("detail", 820001, null, null), "OK").path("event");
        assertThat(published.path("confirmed").asInt()).isEqualTo(2);
        assertThat(published.path("waiting").asInt()).isEqualTo(1);
        assertThat(OffsetDateTime.parse(published.path("starts_at").asText())).isNotNull();

        assertThat(result(read("detail", 820101, null, null), "DENIED").has("event")).isFalse();
        result(read("detail", 820101, ADMIN_ID, ADMIN), "DENIED");
        result(read("detail", 820101, ORGANIZER_ID, "c0".repeat(32)), "DENIED");
        result(read("detail", 820101, ORGANIZER_ID, "c3".repeat(32)), "DENIED");
        assertThat(result(read("detail", 820101, ORGANIZER_ID, OWNER), "OK")
                .path("event").path("owner_id").asInt()).isEqualTo(ORGANIZER_ID);
        result(read("detail", 820102, ADMIN_ID, ADMIN), "OK");
        result(read("detail", 820102, null, null), "DENIED");
        result(read("detail", 829999, null, null), "NOT_FOUND");
    }

    @Test
    void restrictsOrganizerListsAndOrdersFilteredApprovalSubmissions() {
        var owned = result(read("organizer", null, ORGANIZER_ID, OWNER), "OK").path("rows");
        assertThat(owned).hasSize(3).allMatch(event -> event.path("id").asInt() >= 820101);
        var queue = result(read("queue", ORGANIZER_ID, ADMIN_ID, ADMIN), "OK").path("rows");
        assertThat(queue).allMatch(event -> event.path("owner_id").asInt() == ORGANIZER_ID)
                .extracting(event -> event.path("id").asInt()).containsExactly(820103, 820102);
        var owners = result(read("owners", null, ADMIN_ID, ADMIN), "OK").path("rows");
        assertThat(owners).anyMatch(owner -> owner.path("id").asInt() == ORGANIZER_ID
                && owner.path("email").asText().equals("event-read@fixture.invalid"));
        for (String action : List.of("queue", "owners")) {
            assertThat(result(read(action, null, ORGANIZER_ID, OWNER), "DENIED").has("rows")).isFalse();
            result(read(action, null, ADMIN_ID, OWNER), "DENIED");
        }
        result(read("organizer", null, ADMIN_ID, ADMIN), "DENIED");
    }

    @Test
    void exposesVenueCapacityOnlyToAnOrganizerWithAMatchingLiveSession() {
        assertThat(venues(ORGANIZER_ID, OWNER, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(venues(ORGANIZER_ID, null, token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        var choices = venues(ORGANIZER_ID, OWNER, token);
        assertThat(choices.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(choices.getBody()).anyMatch(venue -> venue.path("id").asInt() == 810001
                && venue.path("capacity").asInt() == 20);
        assertThat(venues(ADMIN_ID, ADMIN, token).getBody()).isEmpty();
        assertThat(venues(ORGANIZER_ID, ADMIN, token).getBody()).isEmpty();
        assertThat(venues(ORGANIZER_ID, "c3".repeat(32), token).getBody()).isEmpty();
    }

    private ResponseEntity<JsonNode> venues(int viewer, String hash, String bearer) {
        var request = new HttpEntity<>(Map.of("id", viewer), headers(hash, bearer));
        return http.postForEntity("/internal/venues/options", request, JsonNode.class);
    }

    private ResponseEntity<JsonNode> read(String action, Integer id, Integer viewer, String hash) {
        return call(action, id, viewer, hash, token);
    }

    private ResponseEntity<JsonNode> call(String action, Integer id, Integer viewer, String hash, String bearer) {
        var payload = new HashMap<String, Object>();
        payload.put("action", action);
        if (id != null) payload.put("id", id);
        if (viewer != null) payload.put("viewerId", viewer);
        return http.postForEntity("/internal/events/read", new HttpEntity<>(payload, headers(hash, bearer)), JsonNode.class);
    }

    private static HttpHeaders headers(String hash, String bearer) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        if (hash != null) headers.set("X-CEMS-Session-Hash", hash);
        return headers;
    }

    private static JsonNode result(ResponseEntity<JsonNode> response, String expected) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().path("result").asText()).isEqualTo(expected);
        return response.getBody();
    }
}
