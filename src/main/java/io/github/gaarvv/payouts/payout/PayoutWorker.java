package io.github.gaarvv.payouts.payout;

import java.util.Optional;

import io.github.gaarvv.payouts.bank.BankClient;
import io.github.gaarvv.payouts.bank.BankClient.BankResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Sends accepted payouts to the bank. Safe to run in several threads or several copies of the app. */
@Component
public class PayoutWorker {

    private static final Logger log = LoggerFactory.getLogger(PayoutWorker.class);

    private final PayoutRepository payouts;
    private final PayoutSettlement settlement;
    private final BankClient bank;
    private final WorkerProperties config;

    PayoutWorker(PayoutRepository payouts, PayoutSettlement settlement, BankClient bank, WorkerProperties config) {
        this.payouts = payouts;
        this.settlement = settlement;
        this.bank = bank;
        this.config = config;
    }

    /** Works through every payout that is ready now. */
    public void processAll() {
        Optional<Payout> next;
        while ((next = payouts.claimNext(config.lease())).isPresent()) {
            process(next.get());
        }
    }

    /**
     * There is no transaction around this on purpose: a slow bank must not keep a database connection and row locks
     * busy. The claim protects the payout in the meantime.
     */
    private void process(Payout payout) {
        BankResult result;
        try {
            // The payout id is the bank's reference, so a retry can never look like a new transfer.
            result = bank.send(payout.id(), payout.destination(), payout.amountPaise());
        } catch (RuntimeException e) {
            // Any error here could have happened after the money moved, so treat them all as "don't know".
            log.warn("Payout {}: no clear answer on attempt {}: {}", payout.id(), payout.attempts(), e.toString());
            settlement.unclear(payout);
            return;
        }
        switch (result) {
            case PAID -> settlement.paid(payout);
            case REFUSED -> settlement.refused(payout);
        }
        log.info("Payout {}: {}", payout.id(), result);
    }
}
