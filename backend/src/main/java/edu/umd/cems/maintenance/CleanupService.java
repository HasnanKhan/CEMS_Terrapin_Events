package edu.umd.cems.maintenance;

import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.maintenance.enabled", havingValue = "true")
class CleanupService {
    private final RestrictedPostgres database;

    CleanupService(@Value("${cems.maintenance.db-url}") String url,
                   @Value("${cems.maintenance.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_maintenance", password);
    }

    Counts cleanup() {
        return database.jdbc().queryForObject("select expired_sessions, stale_rate_limits from cems_maintenance.cleanup_expired()",
                (row, index) -> new Counts(row.getInt(1), row.getInt(2)));
    }

    @PreDestroy
    void close() {
        database.close();
    }

    record Counts(int expiredSessions, int staleRateLimits) {}
}
