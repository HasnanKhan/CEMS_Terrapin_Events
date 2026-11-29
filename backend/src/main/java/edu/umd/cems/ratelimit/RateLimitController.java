package edu.umd.cems.ratelimit;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;
import java.util.regex.Pattern;

@RestController
@ConditionalOnProperty(name = "cems.rate.enabled", havingValue = "true")
class RateLimitController {
    private static final Set<String> SCOPES = Set.of("login", "signup", "registration");
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private final RateLimitService service;

    RateLimitController(RateLimitService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/rate-limit/consume", consumes = "application/json")
    ResponseEntity<Decision> consume(@RequestBody Counter request) {
        if (request.scope() == null || !SCOPES.contains(request.scope())
                || request.digest() == null || !DIGEST.matcher(request.digest()).matches()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return ResponseEntity.ok(new Decision(service.consume(request.scope(), request.digest())));
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

    record Counter(String scope, String digest) {}
    record Decision(boolean allowed) {}
}
