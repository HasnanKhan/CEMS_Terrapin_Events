package edu.umd.cems.notification;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "cems.inbox.enabled", havingValue = "true")
class InboxController {
    private final InboxService inbox;

    InboxController(InboxService inbox) {
        this.inbox = inbox;
    }

    @PostMapping(path = "/internal/notifications/inbox", consumes = "application/json")
    ResponseEntity<String> list(@RequestBody Viewer request,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash) {
        if (request.id() == null || request.id() < 1 || hash == null || !hash.matches("[0-9a-f]{64}")) {
            return ResponseEntity.badRequest().build();
        }
        try {
            String rows = inbox.read(hash, request.id());
            if (rows == null) return ResponseEntity.noContent().build();
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(rows);
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

    record Viewer(Integer id) {}
}
