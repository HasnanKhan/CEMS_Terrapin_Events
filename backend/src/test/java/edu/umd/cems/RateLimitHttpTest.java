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
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.rate.enabled=true")
class RateLimitHttpTest {
    @Autowired private TestRestTemplate http;
    @Value("${cems.rate.service-token}") private String token;
    @Value("${cems.rate.db-url}") private String url;
    @Value("${cems.rate.db-password}") private String password;
    @Value("${CEMS_TEST_DB_OWNER_USER}") private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}") private String ownerPassword;

    @Test
    void sharesTheOldCounterAndSerializesConcurrentRequests() throws Exception {
        String key = UUID.randomUUID().toString().replace("-", "").repeat(2);
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var old = db.prepareStatement("select public.consume_rate_limit('registration', ?, 10)")) {
            old.setString(1, key);
            try (var decision = old.executeQuery()) {
                assertThat(decision.next()).isTrue();
                assertThat(decision.getBoolean(1)).isTrue();
            }
        }
        var results = IntStream.range(0, 13)
                .mapToObj(n -> CompletableFuture.supplyAsync(() -> allowed("registration", key))).toList();
        int accepted = 0;
        for (var result : results) if (result.get(10, TimeUnit.SECONDS)) accepted++;
        assertThat(accepted).isEqualTo(9);
        assertThat(allowed("registration", key)).isFalse();
        assertThat(allowed("login", key)).isTrue();
        assertThat(allowed("signup", key)).isTrue();
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var aged = db.prepareStatement("""
                     update public.rate_limits set attempts=array_prepend(now()-interval '61 seconds', attempts[2:10])
                     where scope='registration' and subject=?
                     """)) {
            aged.setString(1, key);
            assertThat(aged.executeUpdate()).isEqualTo(1);
        }
        assertThat(allowed("registration", key)).isTrue();
        assertThat(allowed("registration", key)).isFalse();
    }

    @Test
    void validatesTheServiceBearerAndRestrictsDatabaseAuthority() throws Exception {
        String key = "78".repeat(32);
        assertThat(consume("signup", key, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(consume("signup", key, "00".repeat(32)).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(consume("signup", "raw-subject", token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(consume("other", key, token).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        try (var db = DriverManager.getConnection(url, "terrapin_rate", password);
             var statement = db.createStatement()) {
            for (String sql : new String[]{"select * from public.rate_limits", "select password_hash from public.accounts",
                    "delete from public.rate_limits where false"}) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        e -> assertThat(e.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private boolean allowed(String scope, String key) {
        var response = consume(scope, key, token);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isNotNull();
        return response.getBody().path("allowed").asBoolean();
    }

    private ResponseEntity<JsonNode> consume(String scope, String key, String bearer) {
        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (bearer != null) headers.setBearerAuth(bearer);
        var request = new HttpEntity<>(Map.of("scope", scope, "digest", key), headers);
        return http.postForEntity("/internal/rate-limit/consume", request, JsonNode.class);
    }
}
