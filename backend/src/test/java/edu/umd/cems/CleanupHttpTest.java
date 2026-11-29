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
import org.springframework.http.ResponseEntity;

import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.boot.test.context.SpringBootTest.WebEnvironment.RANDOM_PORT;

@SpringBootTest(webEnvironment = RANDOM_PORT, properties = "cems.maintenance.enabled=true")
class CleanupHttpTest {
    private static final String PATH = "/internal/maintenance/cleanup";

    @Autowired
    private TestRestTemplate http;
    @Value("${cems.maintenance.service-token}")
    private String token;
    @Value("${cems.maintenance.db-url}")
    private String url;
    @Value("${cems.maintenance.db-password}")
    private String password;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String ownerPassword;

    @Test
    void keepsActiveRecordsAndUsesBoundedBatchesWithoutWaitingOnLocks() throws SQLException {
        try (var db = DriverManager.getConnection(url, owner, ownerPassword);
             var statement = db.createStatement()) {
            assertThat(db.getCatalog()).isEqualTo("terrapin_maintenance_test");
            statement.execute("""
                    insert into accounts(id,name,email,password_hash) overriding system value
                    values(900001,'Cleanup fixture','cleanup@fixture.invalid','fixture only');
                    insert into sessions(token_hash,account_id,expires_at,absolute_expires_at)
                    select lpad(to_hex(n),64,'0'),900001,
                        case when n <= 1001 then now()-interval '1 hour' else now()+interval '1 hour' end,
                        case when n = 1002 then now()-interval '1 hour' else now()+interval '2 hours' end
                    from generate_series(1,1003) n;
                    insert into rate_limits(scope,subject,attempts,last_seen)
                    select 'login',n::text,array[now()],
                        case when n <= 1001 then now()-interval '2 hours' else now() end
                    from generate_series(1,1002) n
                    """);

            assertThat(clean(null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(clean("ab".repeat(32)).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
            assertThat(http.getForEntity(PATH, String.class).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
            db.setAutoCommit(false);
            statement.execute("select token_hash from sessions where token_hash=lpad('1',64,'0') for update");
            statement.execute("select subject from rate_limits where scope='login' and subject='1' for update");
            assertCounts(clean(token), 1000, 1000);
            assertCounts(clean(token), 1, 0);
            db.commit();
            assertCounts(clean(token), 1, 1);
            assertCounts(clean(token), 0, 0);
            try (var rows = statement.executeQuery("""
                    select (select count(*) from sessions where token_hash=lpad(to_hex(1003),64,'0')),
                        (select count(*) from rate_limits where subject='1002')
                    """)) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getInt(1)).isEqualTo(1);
                assertThat(rows.getInt(2)).isEqualTo(1);
            }
        }
    }

    @Test
    void keepsDirectSessionAndCounterAccessAwayFromTheCleanupLogin() throws SQLException {
        try (var db = DriverManager.getConnection(url, "terrapin_maintenance", password);
             var statement = db.createStatement()) {
            for (String sql : new String[]{
                    "select token_hash from public.sessions where false", "delete from public.sessions where false",
                    "delete from public.rate_limits where false", "select password_hash from public.accounts where false"
            }) {
                assertThatThrownBy(() -> statement.execute(sql)).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("42501"));
            }
        }
    }

    private ResponseEntity<JsonNode> clean(String credential) {
        var headers = new HttpHeaders();
        if (credential != null) headers.setBearerAuth(credential);
        return http.postForEntity(PATH, new HttpEntity<>(headers), JsonNode.class);
    }

    private static void assertCounts(ResponseEntity<JsonNode> response, int sessions, int limits) {
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        assertThat(response.getBody().path("expiredSessions").asInt()).isEqualTo(sessions);
        assertThat(response.getBody().path("staleRateLimits").asInt()).isEqualTo(limits);
    }
}
