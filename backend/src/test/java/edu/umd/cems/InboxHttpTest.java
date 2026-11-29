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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.inbox.enabled=true")
class InboxHttpTest {
    private static final String PATH = "/internal/notifications/inbox";
    private static final String FIRST = "d0".repeat(32);
    private static final String SECOND = "d1".repeat(32);

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.inbox.service-token}")
    private String token;
    @Value("${cems.inbox.db-url}")
    private String url;
    @Value("${cems.inbox.db-password}")
    private String password;

    @Test
    void readsOnlyTheCallersNewestHundredMessages() {
        var response = inbox(FIRST, token, 810015);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var messages = response.getBody();
        assertThat(messages.size()).isEqualTo(100);
        assertThat(messages.get(0).path("message").asText()).isEqualTo("Inbox fixture 101");
        assertThat(messages.get(99).path("message").asText()).isEqualTo("Inbox fixture 2");
        assertThat(messages.get(0).fieldNames()).toIterable()
                .containsExactlyInAnyOrder("id", "event_id", "message", "delivered_at");
        var other = inbox(SECOND, token, 810016).getBody();
        assertThat(other).extracting(item -> item.path("message").asText()).containsExactly("Another attendee inbox");
    }

    @Test
    void checksBothTheBearerAndCurrentSessionBeforeDisclosingMessages() {
        for (var response : new ResponseEntity<?>[]{
                inbox(FIRST, null, 810015),
                inbox(FIRST, "11".repeat(32), 810015)
        }) {
            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(response.getBody()).isNull();
        }
        assertThat(inbox(SECOND, token, 810015).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        for (String expiredHash : new String[]{"d2", "d3"}) {
            assertThat(inbox(expiredHash.repeat(32), token, 810015).getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        }
        assertThat(inbox(FIRST, token, 0).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(inbox("invalid", token, 810015).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(http.getForEntity(PATH, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    void grantsAccessOnlyThroughTheInboxFunction() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_notification", password);
             var statement = db.createStatement()) {
            for (String sql : new String[]{"select message from public.notifications where false",
                    "select token_hash from public.sessions where false", "delete from public.notifications where false"}) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private ResponseEntity<JsonNode> inbox(String hash, String credential, int viewerId) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (credential != null) headers.setBearerAuth(credential);
        headers.set("X-CEMS-Session-Hash", hash);
        return http.postForEntity(PATH, new HttpEntity<>(Map.of("id", viewerId), headers), JsonNode.class);
    }
}
