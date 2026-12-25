package io.github.gaarvv.payouts.account;

import java.time.OffsetDateTime;
import java.util.UUID;

/** One change to a balance. */
public record LedgerEntry(long id, Type type, UUID referenceId, long amountPaise, long balanceAfterPaise,
                          OffsetDateTime createdAt) {

    public enum Type { DEPOSIT, PAYOUT, REFUND }
}
