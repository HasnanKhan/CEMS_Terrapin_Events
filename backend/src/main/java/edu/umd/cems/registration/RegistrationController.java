package edu.umd.cems.registration;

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
@ConditionalOnProperty(name = "cems.registration.enabled", havingValue = "true")
class RegistrationController {
    private static final Pattern HEX_DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern IP_CHARACTERS = Pattern.compile("[0-9A-Fa-f.:]{2,45}");
    private final RegistrationService service;

    RegistrationController(RegistrationService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/registration/seat-change", consumes = "application/json")
    ResponseEntity<RegistrationResult> change(@RequestBody SeatChange request,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash,
            @RequestHeader(value = "X-CEMS-Source-IP", required = false) String sourceIp) {
        if (hash == null || !HEX_DIGEST.matcher(hash).matches()
                || (sourceIp != null && !IP_CHARACTERS.matcher(sourceIp).matches())) {
            return ResponseEntity.badRequest().build();
        }
        try {
            var result = service.changeSeats(hash, request, sourceIp);
            return ResponseEntity.status(result.httpStatus()).body(result);
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

}
