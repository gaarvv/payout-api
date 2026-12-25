package io.github.gaarvv.payouts.payout;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/** Runs the worker in the background. Tests switch it off and call the worker themselves. */
@Configuration
@EnableScheduling
@ConditionalOnProperty("payouts.worker.enabled")
class PayoutScheduler {

    private final PayoutWorker worker;

    PayoutScheduler(PayoutWorker worker) {
        this.worker = worker;
    }

    @Scheduled(fixedDelayString = "${payouts.worker.poll-interval}")
    void run() {
        worker.processAll();
    }
}
