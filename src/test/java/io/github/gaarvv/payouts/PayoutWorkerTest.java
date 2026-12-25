package io.github.gaarvv.payouts;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.gaarvv.payouts.bank.SimulatedBank;
import io.github.gaarvv.payouts.payout.Payout;
import io.github.gaarvv.payouts.payout.PayoutRepository;
import io.github.gaarvv.payouts.payout.PayoutSettlement;
import io.github.gaarvv.payouts.payout.PayoutWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;

/** Sending payouts to the bank: races, lost replies, refusals and crashes. */
class PayoutWorkerTest extends ApiTest {

    @Autowired PayoutWorker worker;
    @Autowired PayoutRepository payouts;
    @Autowired PayoutSettlement settlement;
    @Autowired SimulatedBank bank;

    @Test
    void paysAPayout() {
        String account = accountWith(1_000);
        UUID payout = payoutTo(account, "asha@bank");

        worker.processAll();

        assertThat(status(payout)).isEqualTo("PAID");
        assertThat(bank.transfersFor(payout)).isEqualTo(1);
        assertThat(balance(account)).isEqualTo(600);
    }

    @Test
    void onlyOneWorkerCanClaimAPayout() throws Exception {
        payoutTo(accountWith(1_000), "asha@bank");

        var claims = allAtOnce(20, () -> payouts.claimNext(Duration.ofSeconds(30)));

        assertThat(claims).filteredOn(c -> c.isPresent()).hasSize(1);
    }

    @Test
    void manyWorkersPayManyPayoutsOnceEach() throws Exception {
        String account = accountWith(100_000);
        List<UUID> ids = java.util.stream.IntStream.range(0, 100)
                .mapToObj(i -> UUID.fromString((String) requestPayout(account, "order-" + i, 10, "asha@bank").getBody().get("id")))
                .toList();

        allAtOnce(8, () -> { worker.processAll(); return null; });

        assertThat(ids).allSatisfy(id -> assertThat(bank.transfersFor(id)).isEqualTo(1));
        assertThat(count("SELECT count(*) FROM payouts WHERE status = 'PAID' AND attempts = 1")).isEqualTo(100);
    }

    @Test
    void aLostReplyIsRetriedWithoutPayingTwice() {
        String account = accountWith(1_000);
        UUID payout = payoutTo(account, "lost-reply@bank");

        worker.processAll();
        assertThat(status(payout)).as("not refunded while nobody knows").isEqualTo("PENDING");
        assertThat(balance(account)).isEqualTo(600);

        skipTheWait();
        worker.processAll();

        assertThat(status(payout)).isEqualTo("PAID");
        assertThat(bank.transfersFor(payout)).isEqualTo(1);
        assertThat(balance(account)).isEqualTo(600);
    }

    @Test
    void retriesWaitTheirTurn() {
        UUID payout = payoutTo(accountWith(1_000), "lost-reply@bank");

        worker.processAll();
        worker.processAll();

        assertThat(status(payout)).isEqualTo("PENDING");
        assertThat(count("SELECT attempts FROM payouts")).isEqualTo(1);
    }

    @Test
    void aRefusedPayoutIsRefundedOnce() throws Exception {
        String account = accountWith(1_000);
        UUID id = payoutTo(account, "refuse@bank");
        Payout claimed = payouts.claimNext(Duration.ofSeconds(30)).orElseThrow();

        allAtOnce(20, () -> { settlement.refused(claimed); return null; });

        assertThat(status(id)).isEqualTo("FAILED");
        assertThat(balance(account)).isEqualTo(1_000);
        assertThat(count("SELECT count(*) FROM ledger_entries WHERE type = 'REFUND'")).isEqualTo(1);
    }

    @Test
    void aBankThatNeverAnswersEndsInReviewAndKeepsTheMoneyAside() {
        String account = accountWith(1_000);
        UUID payout = payoutTo(account, "down@bank");

        for (int i = 0; i < 5; i++) {
            worker.processAll();
            skipTheWait();
        }

        assertThat(status(payout)).isEqualTo("NEEDS_REVIEW");
        assertThat(count("SELECT attempts FROM payouts")).isEqualTo(3);
        assertThat(balance(account)).as("it may have been paid, so no refund").isEqualTo(600);
    }

    @Test
    void aPayoutLeftBehindByACrashedWorkerIsPickedUpAgain() {
        UUID payout = payoutTo(accountWith(1_000), "asha@bank");
        payouts.claimNext(Duration.ofSeconds(30)); // this worker "crashes" here

        worker.processAll();
        assertThat(status(payout)).as("still claimed").isEqualTo("PROCESSING");

        skipTheWait();
        worker.processAll();
        assertThat(status(payout)).isEqualTo("PAID");
        assertThat(bank.transfersFor(payout)).isEqualTo(1);
    }

    @Test
    void aSlowWorkerCannotReleaseAPayoutSomeoneElseNowOwns() {
        UUID id = payoutTo(accountWith(1_000), "asha@bank");
        Payout slow = payouts.claimNext(Duration.ofSeconds(30)).orElseThrow();
        skipTheWait();
        payouts.claimNext(Duration.ofSeconds(30)).orElseThrow();

        settlement.unclear(slow);

        assertThat(status(id)).isEqualTo("PROCESSING");
    }

    @Test
    void theLedgerExplainsEveryBalance() {
        String account = accountWith(1_000);
        requestPayout(account, "order-1", 400, "asha@bank");
        requestPayout(account, "order-2", 100, "refuse@bank");
        worker.processAll();

        List<Map<String, Object>> entries = http.get().uri("/accounts/" + account + "/ledger").retrieve()
                .body(new ParameterizedTypeReference<>() { });

        assertThat(entries).extracting(e -> e.get("type"))
                .containsExactly("DEPOSIT", "PAYOUT", "PAYOUT", "REFUND");
        assertThat(entries).extracting(e -> e.get("balanceAfterPaise")).containsExactly(1000, 600, 500, 600);
        assertThat(count("SELECT sum(amount_paise)::bigint FROM ledger_entries")).isEqualTo(balance(account));
    }

    private UUID payoutTo(String account, String destination) {
        return UUID.fromString((String) requestPayout(account, "order-1", 400, destination).getBody().get("id"));
    }

    /** Pretends the retry delay (or a worker's claim) has run out. */
    private void skipTheWait() {
        jdbc.sql("UPDATE payouts SET available_at = now() - interval '1 second'").update();
    }
}
