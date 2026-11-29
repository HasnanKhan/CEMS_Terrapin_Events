package edu.umd.cems.registration;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(name = "cems.registration.enabled", havingValue = "true")
class RegistrationRepository {
    private final HikariDataSource pool;
    private final JdbcTemplate db;

    RegistrationRepository(@Value("${cems.registration.db-url}") String url,
                           @Value("${cems.registration.db-password}") String password) {
        if (!url.startsWith("jdbc:postgresql://") || password.isBlank()) {
            throw new IllegalArgumentException("Configure the separate Spring registration database connection");
        }
        var config = new HikariConfig();
        config.setPoolName("cems-registration");
        config.setJdbcUrl(url);
        config.setUsername("terrapin_registration");
        config.setPassword(password);
        config.setInitializationFailTimeout(-1);
        config.setConnectionTimeout(2_000);
        config.setValidationTimeout(1_000);
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(4);
        config.setConnectionInitSql("""
                do $$ begin
                    if session_user <> 'terrapin_registration' or current_user <> 'terrapin_registration' then
                        raise exception 'Unexpected registration database role';
                    end if;
                end $$;
                """);
        config.addDataSourceProperty("connectTimeout", 3);
        config.addDataSourceProperty("socketTimeout", 5);
        pool = new HikariDataSource(config);
        db = new JdbcTemplate(pool);
        db.setQueryTimeout(4);
    }

    RegistrationResult change(String hash, SeatChange request, String sourceIp) {
        return db.queryForObject("""
                select result->>'result', (result->>'id')::int, result->>'status', (result->>'position')::int
                from cems_registration.change_seats(?, ?, ?, ?, ?, cast(? as inet)) response(result)
                """, (row, index) -> new RegistrationResult(RegistrationResult.Outcome.valueOf(row.getString(1)),
                        row.getObject(2, Integer.class), row.getString(3), row.getObject(4, Integer.class)),
                hash, request.action(), request.id(), request.expectedStatus(), request.capacity(), sourceIp);
    }

    String read(String hash, Integer viewerId, String view, Integer eventId, Integer page) {
        return db.queryForObject("select cems_registration.read_registrations(?, ?, ?, ?, ?)::text",
                String.class, hash, viewerId, view, eventId, page);
    }

    @PreDestroy
    void close() {
        pool.close();
    }
}
