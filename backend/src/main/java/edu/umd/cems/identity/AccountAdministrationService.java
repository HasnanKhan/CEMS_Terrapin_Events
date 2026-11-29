package edu.umd.cems.identity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.umd.cems.db.RestrictedPostgres;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.accounts.enabled", havingValue = "true")
class AccountAdministrationService {
    private final RestrictedPostgres database;
    private final ObjectMapper json;

    AccountAdministrationService(@Value("${cems.accounts.db-url}") String url,
            @Value("${cems.accounts.db-password}") String password, ObjectMapper json) {
        database = new RestrictedPostgres(url, "terrapin_account_admin", password);
        this.json = json;
    }

    JsonNode manage(String hash, Request request, String sourceIp) {
        String response = switch (request.action()) {
            case "list" -> database.jdbc().queryForObject("select cems_account_admin.directory(?, ?)::text",
                    String.class, hash, request.viewerId());
            case "update" -> database.jdbc().queryForObject("""
                    select cems_account_admin.update_account(?, ?, ?, cast(? as jsonb), ?, cast(? as inet))::text
                    """, String.class, hash, request.viewerId(), request.id(),
                    request.roles() == null ? null : request.roles().toString(), request.active(), sourceIp);
            default -> "{\"result\":\"INVALID_REQUEST\"}";
        };
        if (response == null) return json.createObjectNode().put("result", "ACCESS_DENIED");
        try {
            return json.readTree(response);
        } catch (JsonProcessingException malformed) {
            throw new IllegalStateException("Invalid account administration response", malformed);
        }
    }

    @PreDestroy
    void close() {
        database.close();
    }

    record Request(String action, Integer viewerId, Integer id, JsonNode roles, Boolean active) {}
}
