package io.github.gaarvv.payouts.payout;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Payout(UUID id, UUID accountId, long amountPaise, String destination, Status status, int attempts,
                     String failureReason, OffsetDateTime createdAt, OffsetDateTime updatedAt) {

    public enum Status {
        /** Waiting for a worker. */
        PENDING,
        /** A worker has claimed it and may be talking to the bank. */
        PROCESSING,
        /** The bank confirmed it. Final. */
        PAID,
        /** The bank refused it and the money went back to the balance. Final. */
        FAILED,
        /** The bank never gave a clear answer, so a person has to find out. The money stays set aside. */
        NEEDS_REVIEW
    }
}
