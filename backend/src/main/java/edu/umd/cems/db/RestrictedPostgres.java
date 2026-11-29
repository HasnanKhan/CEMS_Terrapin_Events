package edu.umd.cems.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.core.JdbcTemplate;

public final class RestrictedPostgres implements AutoCloseable {
    private final HikariDataSource pool;
    private final JdbcTemplate jdbc;

    public RestrictedPostgres(String url, String role, String password) {
        if (!url.startsWith("jdbc:postgresql://") || !role.matches("[a-z_]{1,63}") || password.isBlank()) {
            throw new IllegalArgumentException("Configure the separate database connection for " + role);
        }
        var config = new HikariConfig();
        config.setPoolName(role);
        config.setJdbcUrl(url);
        config.setUsername(role);
        config.setPassword(password);
        config.setInitializationFailTimeout(-1);
        config.setConnectionTimeout(2_000);
        config.setValidationTimeout(1_000);
        config.setMinimumIdle(0);
        config.setMaximumPoolSize(2);
        // The connection URL must never override the restricted runtime role.
        config.setConnectionInitSql("""
                do $$ begin
                    if session_user <> '%1$s' or current_user <> '%1$s' then
                        raise exception 'Unexpected database role';
                    end if;
                end $$;
                """.formatted(role));
        config.addDataSourceProperty("connectTimeout", 3);
        config.addDataSourceProperty("socketTimeout", 5);
        pool = new HikariDataSource(config);
        jdbc = new JdbcTemplate(pool);
        jdbc.setQueryTimeout(3);
    }

    public JdbcTemplate jdbc() {
        return jdbc;
    }

    @Override
    public void close() {
        pool.close();
    }
}
