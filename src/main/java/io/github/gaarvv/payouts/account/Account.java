package io.github.gaarvv.payouts.account;

import java.time.OffsetDateTime;
import java.util.UUID;

public record Account(UUID id, String ownerName, long balancePaise, OffsetDateTime createdAt) {
}
