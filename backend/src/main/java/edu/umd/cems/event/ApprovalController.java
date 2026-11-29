package edu.umd.cems.event;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

@RestController
@ConditionalOnProperty(name = "cems.approval.enabled", havingValue = "true")
class ApprovalController {
    private static final Pattern HEX_DIGEST = Pattern.compile("[0-9a-f]{64}");
    private static final Pattern IP_CHARACTERS = Pattern.compile("[0-9A-Fa-f.:]{2,45}");
    private final ApprovalService service;

    ApprovalController(ApprovalService service) {
        this.service = service;
    }

    @PostMapping(path = "/api/events/{id}/decision", consumes = "application/json")
    ResponseEntity<DecisionResult> decide(@PathVariable int id, @RequestBody DecisionRequest request,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash,
            @RequestHeader(value = "X-CEMS-Source-IP", required = false) String sourceIp) {
        if (id < 1 || !"approve".equals(request.decision()) || hash == null || !HEX_DIGEST.matcher(hash).matches()
                || (sourceIp != null && !IP_CHARACTERS.matcher(sourceIp).matches())) {
            return ResponseEntity.badRequest().build();
        }
        try {
            var result = service.approve(id, hash, sourceIp);
            var status = switch (result) {
                case PUBLISHED -> HttpStatus.OK;
                case SESSION_ENDED -> HttpStatus.UNAUTHORIZED;
                case ACCESS_DENIED -> HttpStatus.FORBIDDEN;
                case EVENT_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case EVENT_STARTED, APPROVAL_CLOSED -> HttpStatus.CONFLICT;
                case EVENT_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            return ResponseEntity.status(status).body(new DecisionResult(result));
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }

    record DecisionRequest(String decision) {}

    record DecisionResult(ApprovalService.Result result) {}
}
