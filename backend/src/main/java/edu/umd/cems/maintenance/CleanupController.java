package edu.umd.cems.maintenance;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "cems.maintenance.enabled", havingValue = "true")
class CleanupController {
    private final CleanupService service;

    CleanupController(CleanupService service) {
        this.service = service;
    }

    @PostMapping("/internal/maintenance/cleanup")
    ResponseEntity<CleanupService.Counts> cleanup() {
        try {
            return ResponseEntity.ok(service.cleanup());
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
