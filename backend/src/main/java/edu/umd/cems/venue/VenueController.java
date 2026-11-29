package edu.umd.cems.venue;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.regex.Pattern;

@RestController
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
class VenueController {
    private static final Pattern DIGEST = Pattern.compile("[0-9a-f]{64}");
    private final VenueService service;

    VenueController(VenueService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/venues/options", consumes = "application/json")
    ResponseEntity<List<VenueService.VenueOption>> options(@RequestBody Viewer viewer,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash) {
        if (viewer.id() < 1 || hash == null || !DIGEST.matcher(hash).matches()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            return ResponseEntity.ok(service.organizerOptions(viewer.id(), hash));
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

    record Viewer(int id) {}
}
