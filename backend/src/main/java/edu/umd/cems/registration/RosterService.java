package edu.umd.cems.registration;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.registration.enabled", havingValue = "true")
class RosterService {
    private final RegistrationRepository repository;
    private final ObjectMapper json;

    RosterService(RegistrationRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    JsonNode read(String sessionHash, Integer viewerId, String view, Integer eventId, Integer page) {
        try {
            return json.readTree(repository.read(sessionHash, viewerId, view, eventId, page));
        } catch (JsonProcessingException malformed) {
            throw new IllegalStateException("Invalid registration read response", malformed);
        }
    }
}
