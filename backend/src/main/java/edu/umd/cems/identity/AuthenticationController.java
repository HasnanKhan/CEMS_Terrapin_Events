package edu.umd.cems.identity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

@RestController
@ConditionalOnProperty(name = "cems.auth.enabled", havingValue = "true")
class AuthenticationController {
    private final AuthenticationService service;

    AuthenticationController(AuthenticationService service) {
        this.service = service;
    }

    @PostMapping(path = "/internal/auth/session", consumes = "application/json")
    ResponseEntity<AuthenticationService.Result> authenticate(@RequestBody AuthenticationService.Request request,
            @RequestHeader(value = "X-CEMS-Source-IP", required = false) String sourceIp) {
        if (sourceIp != null && !sourceIp.matches("[0-9A-Fa-f.:]{2,45}")) return ResponseEntity.badRequest().build();
        try {
            var result = service.execute(request, sourceIp);
            return ResponseEntity.status(result.httpStatus()).body(result);
        } catch (DataAccessException | TransactionException unavailable) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
        }
    }
}
