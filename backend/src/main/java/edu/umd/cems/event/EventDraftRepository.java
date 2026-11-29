package edu.umd.cems.event;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
class EventDraftRepository {
    private final HikariDataSource pool;
    private final JdbcTemplate db;

    EventDraftRepository(@Value("${cems.events.db-url}") String url,
                         @Value("${cems.events.db-password}") String password) {
        if (!url.startsWith("jdbc:postgresql://") || password.isBlank()) {
            throw new IllegalArgumentException("Configure the separate Spring event database connection");
        }
        var config = new HikariConfig();
        config.setPoolName("cems-events");
        config.setJdbcUrl(url);
        config.setUsername("terrapin_event");
        config.setPassword(password);
        config.setInitializationFailTimeout(-1);
        config.setConnectionTimeout(2_000);
        config.setValidationTimeout(1_000);
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(2);
        config.setConnectionInitSql("""
                do $$ begin
                    if session_user <> 'terrapin_event' or current_user <> 'terrapin_event' then
                        raise exception 'Unexpected event database role';
                    end if;
                end $$;
                """);
        config.addDataSourceProperty("connectTimeout", 3);
        config.addDataSourceProperty("socketTimeout", 5);
        pool = new HikariDataSource(config);
        db = new JdbcTemplate(pool);
        db.setQueryTimeout(3);
    }

    EventService.Decision manage(String hash, String action, Integer id, String draft, String sourceIp) {
        return db.queryForObject("""
                select value->>'result', (value->>'id')::int
                from cems_event.manage_draft(?, ?, ?, cast(? as jsonb), cast(? as inet)) response(value)
                """, (row, index) -> new EventService.Decision(EventService.Outcome.valueOf(row.getString(1)),
                        row.getObject(2, Integer.class)), hash, action, id, draft, sourceIp);
    }

    @PreDestroy
    void close() {
        pool.close();
    }
}
