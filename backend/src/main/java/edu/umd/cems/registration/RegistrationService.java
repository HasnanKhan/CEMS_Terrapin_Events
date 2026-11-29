package edu.umd.cems.registration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "cems.registration.enabled", havingValue = "true")
class RegistrationService {
    private final RegistrationRepository repository;

    RegistrationService(RegistrationRepository repository) {
        this.repository = repository;
    }

    RegistrationResult changeSeats(String sessionHash, SeatChange request, String sourceIp) {
        return repository.change(sessionHash, request, sourceIp);
    }
}
