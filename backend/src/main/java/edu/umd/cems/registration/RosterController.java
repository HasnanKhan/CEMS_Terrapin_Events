package edu.umd.cems.registration;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "cems.registration.enabled", havingValue = "true")
class RosterController {
    private final RosterService service;

    RosterController(RosterService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/registration/read", consumes = "application/json")
    ResponseEntity<JsonNode> read(@RequestBody Query query,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash) {
        if (hash == null || !hash.matches("[0-9a-f]{64}")) return ResponseEntity.badRequest().build();
        try {
            var result = service.read(hash, query.viewerId(), query.view(), query.eventId(), query.page());
            var status = switch (result.path("result").asText()) {
                case "OK" -> HttpStatus.OK;
                case "SESSION_ENDED" -> HttpStatus.UNAUTHORIZED;
                case "ACCESS_DENIED" -> HttpStatus.FORBIDDEN;
                case "INVALID_REQUEST" -> HttpStatus.BAD_REQUEST;
                default -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            return ResponseEntity.status(status).body(result);
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

    record Query(Integer viewerId, String view, Integer eventId, Integer page) {}
}
