package io.github.gaarvv.payouts.payout;

import java.time.Duration;

import io.github.gaarvv.payouts.account.AccountRepository;
import io.github.gaarvv.payouts.account.LedgerEntry.Type;
import io.github.gaarvv.payouts.payout.Payout.Status;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records what the bank said about a payout. */
@Service
public class PayoutSettlement {

    private final PayoutRepository payouts;
    private final AccountRepository accounts;
    private final WorkerProperties config;

    PayoutSettlement(PayoutRepository payouts, AccountRepository accounts, WorkerProperties config) {
        this.payouts = payouts;
        this.accounts = accounts;
        this.config = config;
    }

    public void paid(Payout payout) {
        payouts.finish(payout.id(), Status.PAID, null);
    }

    /** Marks the payout failed and gives the money back, together or not at all. Only the first call refunds. */
    @Transactional
    public void refused(Payout payout) {
        if (payouts.finish(payout.id(), Status.FAILED, "The bank refused the transfer")) {
            accounts.credit(payout.accountId(), payout.amountPaise(), Type.REFUND, payout.id());
        }
    }

    /**
     * Nobody knows whether the money moved, so this never refunds. It retries later with a growing delay, and after
     * too many tries it asks for a person.
     */
    public void unclear(Payout payout) {
        if (payout.attempts() >= config.maxAttempts()) {
            payouts.release(payout, Status.NEEDS_REVIEW, Duration.ZERO, "The bank never gave a clear answer");
            return;
        }
        long doublings = Math.min(payout.attempts() - 1, 10); // stop growing at about 1,000 times the first delay
        Duration wait = config.retryDelay().multipliedBy(1L << doublings);
        payouts.release(payout, Status.PENDING, wait, "Waiting to ask the bank again");
    }
}
