package edu.umd.cems.identity;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.session.enabled", havingValue = "true")
class SessionService {
    private final SessionRepository repository;

    SessionService(SessionRepository repository) {
        this.repository = repository;
    }

    SessionIdentity resolve(String hash) {
        return repository.resolve(hash);
    }
}
