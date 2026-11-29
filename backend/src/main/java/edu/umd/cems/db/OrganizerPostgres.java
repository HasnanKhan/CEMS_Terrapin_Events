package edu.umd.cems.db;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
public class OrganizerPostgres {
    private final RestrictedPostgres database;

    OrganizerPostgres(@Value("${cems.events.db-url}") String url,
                      @Value("${cems.events.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_event", password);
    }

    public JdbcTemplate jdbc() {
        return database.jdbc();
    }

    @PreDestroy
    void close() {
        database.close();
    }
}
