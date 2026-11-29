package edu.umd.cems.audit;

import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.audit.enabled", havingValue = "true")
class AuditService {
    private final RestrictedPostgres database;

    AuditService(@Value("${cems.audit.db-url}") String url, @Value("${cems.audit.db-password}") String password) {
        database = new RestrictedPostgres(url, "terrapin_audit", password);
    }

    boolean record(Entry entry, String hash, String sourceIp) {
        return Boolean.TRUE.equals(database.jdbc().queryForObject(
                "select cems_audit.record_ingress(?, ?, ?, ?, ?, ?)", Boolean.class,
                entry.actorId(), hash, entry.action(), entry.target(), entry.outcome(), sourceIp));
    }

    @PreDestroy
    void close() {
        database.close();
    }

    record Entry(Integer actorId, String action, String target, String outcome) {}
}
