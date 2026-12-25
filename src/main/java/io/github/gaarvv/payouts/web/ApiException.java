package io.github.gaarvv.payouts.web;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** An error the caller should see. Spring turns it into a JSON problem response with this status and message. */
public class ApiException extends ResponseStatusException {

    private ApiException(HttpStatus status, String message) {
        super(status, message);
    }

    public static ApiException notFound(String what, UUID id) {
        return new ApiException(HttpStatus.NOT_FOUND, "There is no " + what + " with id " + id);
    }

    public static ApiException keyReused() {
        return new ApiException(HttpStatus.UNPROCESSABLE_CONTENT,
                "This Idempotency-Key was already used for a request with different details");
    }

    public static ApiException notEnoughMoney() {
        return new ApiException(HttpStatus.CONFLICT, "The balance is too low for this payout");
    }
}
