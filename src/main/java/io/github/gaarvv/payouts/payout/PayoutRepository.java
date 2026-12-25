package io.github.gaarvv.payouts.payout;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Every status change here is "update only if it is still in the state I expect". The database runs those updates one
 * at a time per row, so when several callers race, exactly one sees a changed row.
 */
@Repository
public class PayoutRepository {

    private final JdbcClient jdbc;

    PayoutRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Optional<Payout> find(UUID id) {
        return jdbc.sql("SELECT * FROM payouts WHERE id = :id").param("id", id).query(Payout.class).optional();
    }

    Payout byKey(UUID accountId, String idempotencyKey) {
        return jdbc.sql("SELECT * FROM payouts WHERE account_id = :account AND idempotency_key = :key")
                .param("account", accountId).param("key", idempotencyKey)
                .query(Payout.class).single();
    }

    /**
     * Saves the payout, or returns empty if this account has already used the key.
     *
     * <p>If another request is inserting the same key right now, PostgreSQL makes this one wait until that request
     * commits (then this returns empty) or rolls back (then this insert goes ahead).
     */
    Optional<Payout> insert(UUID accountId, String idempotencyKey, long amountPaise, String destination) {
        return jdbc.sql("""
                        INSERT INTO payouts (id, account_id, idempotency_key, amount_paise, destination)
                        VALUES (:id, :account, :key, :amount, :destination)
                        ON CONFLICT (account_id, idempotency_key) DO NOTHING
                        RETURNING *""")
                .param("id", UUID.randomUUID()).param("account", accountId).param("key", idempotencyKey)
                .param("amount", amountPaise).param("destination", destination)
                .query(Payout.class).optional();
    }

    /**
     * Claims one payout that is ready to be sent.
     *
     * <p>SKIP LOCKED makes workers pass over rows another worker is claiming, so they never wait for each other. A
     * claim lasts for {@code lease}. If the worker crashes, the claim runs out and the payout can be claimed again.
     */
    public Optional<Payout> claimNext(Duration lease) {
        return jdbc.sql("""
                        UPDATE payouts
                        SET status = 'PROCESSING', attempts = attempts + 1, updated_at = now(),
                            available_at = now() + :lease * interval '1 millisecond'
                        WHERE id = (
                            SELECT id FROM payouts
                            WHERE status IN ('PENDING', 'PROCESSING') AND available_at <= now()
                            ORDER BY available_at
                            LIMIT 1
                            FOR UPDATE SKIP LOCKED)
                        RETURNING *""")
                .param("lease", lease.toMillis())
                .query(Payout.class).optional();
    }

    /** @return true if this call finished the payout, false if it was already finished */
    boolean finish(UUID id, Payout.Status finalStatus, String failureReason) {
        return jdbc.sql("""
                        UPDATE payouts SET status = :status, failure_reason = :reason, updated_at = now()
                        WHERE id = :id AND status = 'PROCESSING'""")
                .param("status", finalStatus.name()).param("reason", failureReason).param("id", id)
                .update() == 1;
    }

    /**
     * Gives up a claim after an unclear reply: back to PENDING to retry later, or on to NEEDS_REVIEW.
     *
     * <p>Matching on {@code attempts} makes sure it is still this worker's claim. A slow worker whose claim ran out
     * must not disturb the one that took over.
     */
    boolean release(Payout claimed, Payout.Status nextStatus, Duration wait, String reason) {
        return jdbc.sql("""
                        UPDATE payouts
                        SET status = :status, failure_reason = :reason, updated_at = now(),
                            available_at = now() + :wait * interval '1 millisecond'
                        WHERE id = :id AND status = 'PROCESSING' AND attempts = :attempts""")
                .param("status", nextStatus.name()).param("reason", reason).param("wait", wait.toMillis())
                .param("id", claimed.id()).param("attempts", claimed.attempts())
                .update() == 1;
    }
}
