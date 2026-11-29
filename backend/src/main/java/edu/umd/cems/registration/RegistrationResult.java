package edu.umd.cems.registration;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.springframework.http.HttpStatus;

@JsonInclude(JsonInclude.Include.NON_NULL)
record RegistrationResult(Outcome result, Integer id, String status, Integer position) {
    HttpStatus httpStatus() {
        return switch (result) {
            case CONFIRMED, WAITLISTED -> HttpStatus.CREATED;
            case CANCELLED, LEFT_WAITLIST, CAPACITY_UPDATED -> HttpStatus.OK;
            case SESSION_ENDED -> HttpStatus.UNAUTHORIZED;
            case ACCESS_DENIED, NOT_OWNER -> HttpStatus.FORBIDDEN;
            case REGISTRATION_MISSING, EVENT_MISSING -> HttpStatus.NOT_FOUND;
            case REGISTRATION_CLOSED, CANCELLATION_CLOSED -> HttpStatus.UNPROCESSABLE_ENTITY;
            case STATE_CHANGED, NO_ACTIVE_REGISTRATION, DUPLICATE_REGISTRATION -> HttpStatus.CONFLICT;
            case EVENT_STARTED, BAD_CAPACITY, INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
            case EVENT_BUSY -> HttpStatus.SERVICE_UNAVAILABLE;
        };
    }

    enum Outcome {
        CONFIRMED, WAITLISTED, CANCELLED, LEFT_WAITLIST, CAPACITY_UPDATED,
        SESSION_ENDED, ACCESS_DENIED, NOT_OWNER, REGISTRATION_MISSING, EVENT_MISSING,
        REGISTRATION_CLOSED, CANCELLATION_CLOSED, STATE_CHANGED, NO_ACTIVE_REGISTRATION, DUPLICATE_REGISTRATION,
        EVENT_STARTED, BAD_CAPACITY, INVALID_REQUEST, EVENT_BUSY
    }
}
