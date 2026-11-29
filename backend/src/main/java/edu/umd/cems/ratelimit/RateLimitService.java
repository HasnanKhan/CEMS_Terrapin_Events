package edu.umd.cems.ratelimit;

import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.rate.enabled", havingValue = "true")
class RateLimitService {
    private final RestrictedPostgres database;

    RateLimitService(@Value("${cems.rate.db-url}") String url, @Value("${cems.rate.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_rate", password);
    }

    boolean consume(String scope, String digest) {
        return Boolean.TRUE.equals(database.jdbc().queryForObject(
                "select cems_rate.consume(?, ?)", Boolean.class, scope, digest));
    }

    @PreDestroy
    void close() {
        database.close();
    }
}
