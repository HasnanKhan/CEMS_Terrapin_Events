package edu.umd.cems.event;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "cems.approval.enabled", havingValue = "true")
class ApprovalRepository {
    private final HikariDataSource pool;
    private final JdbcTemplate db;

    ApprovalRepository(@Value("${cems.approval.db-url}") String url,
                       @Value("${cems.approval.db-password}") String password) {
        if (!url.startsWith("jdbc:postgresql://") || password.isBlank()) {
            throw new IllegalArgumentException("Configure the separate Spring approval database connection");
        }
        var config = new HikariConfig();
        config.setPoolName("cems-approval");
        config.setJdbcUrl(url);
        config.setUsername("terrapin_approval");
        config.setPassword(password);
        config.setInitializationFailTimeout(-1);
        config.setConnectionTimeout(2_000);
        config.setValidationTimeout(1_000);
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(2);
        // JDBC URL parameters can override Hikari's username.
        config.setConnectionInitSql("""
                do $$ begin
                    if session_user <> 'terrapin_approval' or current_user <> 'terrapin_approval' then
                        raise exception 'Unexpected approval database role';
                    end if;
                end $$;
                """);
        config.addDataSourceProperty("connectTimeout", 3);
        config.addDataSourceProperty("socketTimeout", 5);
        pool = new HikariDataSource(config);
        db = new JdbcTemplate(pool);
        db.setQueryTimeout(3);
    }

    String publishPendingEvent(int eventId, String hash, String sourceIp) {
        return db.queryForObject("select cems_approval.publish_pending_event(?, ?, cast(? as inet))",
                String.class, hash, eventId, sourceIp);
    }

    @PreDestroy
    void close() {
        pool.close();
    }

}
