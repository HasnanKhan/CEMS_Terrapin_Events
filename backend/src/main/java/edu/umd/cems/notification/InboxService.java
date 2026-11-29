package edu.umd.cems.notification;

import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.inbox.enabled", havingValue = "true")
class InboxService {
    private final RestrictedPostgres database;

    InboxService(@Value("${cems.inbox.db-url}") String url, @Value("${cems.inbox.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_notification", password);
    }

    String read(String hash, int viewer) {
        return database.jdbc().queryForObject("select cems_notification.read_inbox(?, ?)::text", String.class, hash, viewer);
    }

    @PreDestroy
    void close() {
        database.close();
    }
}
