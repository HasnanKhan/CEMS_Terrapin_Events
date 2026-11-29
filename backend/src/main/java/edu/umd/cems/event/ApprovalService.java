package edu.umd.cems.event;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.approval.enabled", havingValue = "true")
class ApprovalService {
    private final ApprovalRepository repository;

    ApprovalService(ApprovalRepository repository) {
        this.repository = repository;
    }

    Result approve(int eventId, String sessionHash, String sourceIp) {
        return Result.valueOf(repository.publishPendingEvent(eventId, sessionHash, sourceIp));
    }

    enum Result { PUBLISHED, SESSION_ENDED, ACCESS_DENIED, EVENT_NOT_FOUND, EVENT_STARTED, APPROVAL_CLOSED, EVENT_BUSY }
}
