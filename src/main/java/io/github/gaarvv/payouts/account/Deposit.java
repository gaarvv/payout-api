package io.github.gaarvv.payouts.account;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Deposit(UUID id, UUID accountId, long amountPaise, OffsetDateTime createdAt) {
}
