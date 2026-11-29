package edu.umd.cems.event;

import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
class EventDraftRepository {
    private final RestrictedPostgres database;

    EventDraftRepository(@Value("${cems.events.db-url}") String url,
                         @Value("${cems.events.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_event", password);
    }

    EventService.Decision manage(String hash, String action, Integer id, String draft, String sourceIp) {
        return database.jdbc().queryForObject("""
                select value->>'result', (value->>'id')::int
                from cems_event.manage_draft(?, ?, ?, cast(? as jsonb), cast(? as inet)) response(value)
                """, (row, index) -> new EventService.Decision(EventService.Outcome.valueOf(row.getString(1)),
                        row.getObject(2, Integer.class)), hash, action, id, draft, sourceIp);
    }

    String read(String action, Integer id, Integer viewer, String hash) {
        return database.jdbc().queryForObject("select cems_event.read_events(?, ?, ?, ?)::text",
                String.class, action, id, viewer, hash);
    }

    @PreDestroy
    void close() {
        database.close();
    }
}
