package edu.umd.cems.event;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.CannotGetJdbcConnectionException;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class ApprovalRepositoryRoleTest {
    @Value("${cems.approval.db-url}")
    private String url;
    @Value("${CEMS_TEST_DB_OWNER_USER}")
    private String owner;
    @Value("${CEMS_TEST_DB_OWNER_PASSWORD}")
    private String password;

    @Test
    void rejectsAnOwnerLoginOverriddenInTheJdbcUrl() {
        String ownerUrl = url + (url.contains("?") ? "&" : "?") + "user=" + URLEncoder.encode(owner, StandardCharsets.UTF_8);
        var repository = new ApprovalRepository(ownerUrl, password);
        try {
            assertThatThrownBy(() -> repository.publishPendingEvent(820022, "ab".repeat(32), null))
                    .isInstanceOf(CannotGetJdbcConnectionException.class)
                    .hasStackTraceContaining("Unexpected approval database role");
        } finally {
            repository.close();
        }
    }
}
