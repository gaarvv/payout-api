package io.github.gaarvv.payouts.web;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The result of a request that is safe to repeat: something new, or what the first request made. */
public record Outcome<T>(T value, boolean isNew) {

    public static <T> Outcome<T> created(T value) {
        return new Outcome<>(value, true);
    }

    public static <T> Outcome<T> repeated(T value) {
        return new Outcome<>(value, false);
    }

    /** 201 for something new, 200 for a repeat. */
    public ResponseEntity<T> toResponse() {
        return ResponseEntity.status(isNew ? HttpStatus.CREATED : HttpStatus.OK).body(value);
    }
}
