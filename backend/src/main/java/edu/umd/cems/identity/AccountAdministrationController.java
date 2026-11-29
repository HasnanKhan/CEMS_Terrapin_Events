package edu.umd.cems.identity;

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
@ConditionalOnProperty(name = "cems.accounts.enabled", havingValue = "true")
class AccountAdministrationController {
    private final AccountAdministrationService service;

    AccountAdministrationController(AccountAdministrationService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/accounts/administration", consumes = "application/json")
    ResponseEntity<JsonNode> manage(@RequestBody AccountAdministrationService.Request request,
            @RequestHeader(value = "X-CEMS-Session-Hash", required = false) String hash,
            @RequestHeader(value = "X-CEMS-Source-IP", required = false) String sourceIp) {
        if (request.action() == null || request.viewerId() == null || request.viewerId() < 1
            || hash == null || !hash.matches("[0-9a-f]{64}")
            || (sourceIp != null && !sourceIp.matches("[0-9A-Fa-f.:]{2,45}"))) {
            return ResponseEntity.badRequest().build();
        }
        try {
            var result = service.manage(hash, request, sourceIp);
            var status = switch (result.path("result").asText()) {
                case "OK", "UPDATED" -> HttpStatus.OK;
                case "ACCESS_DENIED" -> HttpStatus.FORBIDDEN;
                case "SESSION_ENDED" -> HttpStatus.UNAUTHORIZED;
                case "NOT_FOUND" -> HttpStatus.NOT_FOUND;
                case "LAST_ADMIN" -> HttpStatus.CONFLICT;
                case "INVALID_REQUEST" -> HttpStatus.BAD_REQUEST;
                default -> HttpStatus.SERVICE_UNAVAILABLE;
            };
            return ResponseEntity.status(status).body(result);
        } catch (DataAccessException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
