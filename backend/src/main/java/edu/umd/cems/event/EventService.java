package edu.umd.cems.event;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.events.enabled", havingValue = "true")
class EventService {
    private final EventDraftRepository repository;

    EventService(EventDraftRepository repository) {
        this.repository = repository;
    }

    String read(EventController.EventRead request, String hash) {
        return repository.read(request.action(), request.id(), request.viewerId(), hash);
    }

    Decision manage(String hash, DraftChange request, String sourceIp) {
        JsonNode draft = request.draft();
        Integer id = request.id();
        if (id != null && id < 1) return new Decision(Outcome.INVALID_REQUEST, null);
        if ("save".equals(request.action()) && draft != null && draft.isObject()) {
            return repository.manage(hash, "save", id, draft.toString(), sourceIp);
        }
        if ("submit".equals(request.action()) && id != null && draft == null) {
            return repository.manage(hash, "submit", id, null, sourceIp);
        }
        return new Decision(Outcome.INVALID_REQUEST, null);
    }

    record DraftChange(String action, Integer id, JsonNode draft) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Decision(Outcome result, Integer id) {
        HttpStatus httpStatus() {
            return switch (result) {
                case SAVED, SUBMITTED -> HttpStatus.OK;
                case SESSION_ENDED -> HttpStatus.UNAUTHORIZED;
                case ACCESS_DENIED, NOT_OWNER -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case PENDING_LIMIT -> HttpStatus.CONFLICT;
                case EVENT_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
                default -> HttpStatus.BAD_REQUEST;
            };
        }
    }

    enum Outcome {
        SAVED, SUBMITTED, SESSION_ENDED, ACCESS_DENIED, NOT_OWNER, NOT_FOUND, PENDING_LIMIT,
        INVALID_REQUEST, BAD_CAPACITY, INVALID_DATES, DRAFT_CLOSED, EVENT_STARTED, SUBMISSION_CLOSED, EVENT_BUSY
    }
}
