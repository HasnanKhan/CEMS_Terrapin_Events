package edu.umd.cems.audit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

@RestController
@ConditionalOnProperty(name = "cems.audit.enabled", havingValue = "true")
class AuditController {
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private final AuditService service;

    AuditController(AuditService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/audit/ingress", consumes = "application/json")
    ResponseEntity<Void> record(@RequestBody AuditService.Entry entry,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash,
            @RequestHeader(value = "X-CEMS-Source-IP", required = false) String sourceIp) {
        if ((entry.actorId() != null && entry.actorId() < 1) || (hash != null && !DIGEST.matcher(hash).matches())) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return service.record(entry, hash, sourceIp) ? ResponseEntity.noContent().build() : ResponseEntity.badRequest().build();
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
