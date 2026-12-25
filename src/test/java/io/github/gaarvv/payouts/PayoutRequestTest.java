package io.github.gaarvv.payouts;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;

/** Asking for a payout: repeats, races and bad input. */
class PayoutRequestTest extends ApiTest {

    @Test
    void takesTheMoneyFromTheBalanceStraightAway() {
        String account = accountWith(1_000);

        var response = requestPayout(account, "order-1", 400, "asha@bank");

        assertThat(response.getStatusCode().value()).isEqualTo(201);
        assertThat(response.getBody()).containsEntry("status", "PENDING").containsEntry("amountPaise", 400);
        assertThat(balance(account)).isEqualTo(600);
    }

    @Test
    void repeatingARequestReturnsTheFirstPayout() {
        String account = accountWith(1_000);

        var first = requestPayout(account, "order-1", 400, "asha@bank");
        var second = requestPayout(account, "order-1", 400, "asha@bank");

        assertThat(second.getStatusCode().value()).isEqualTo(200);
        assertThat(second.getBody().get("id")).isEqualTo(first.getBody().get("id"));
        assertThat(balance(account)).isEqualTo(600);
    }

    @Test
    void sameKeyWithDifferentDetailsIsRejected() {
        String account = accountWith(1_000);
        requestPayout(account, "order-1", 400, "asha@bank");

        assertThat(requestPayout(account, "order-1", 500, "asha@bank").getStatusCode().value()).isEqualTo(422);
        assertThat(requestPayout(account, "order-1", 400, "someone-else@bank").getStatusCode().value()).isEqualTo(422);
        assertThat(balance(account)).isEqualTo(600);
    }

    @Test
    void twoAccountsCanUseTheSameKey() {
        String asha = accountWith(1_000);
        String ravi = accountWith(1_000);

        assertThat(requestPayout(asha, "order-1", 400, "a@bank").getStatusCode().value()).isEqualTo(201);
        assertThat(requestPayout(ravi, "order-1", 400, "r@bank").getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void twoHundredIdenticalRequestsAtOnceCreateOnePayout() throws Exception {
        String account = accountWith(1_000_000);

        var responses = allAtOnce(200, () -> requestPayout(account, "order-1", 400, "asha@bank"));

        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 201).hasSize(1);
        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 200).hasSize(199);
        assertThat(responses).extracting(r -> r.getBody().get("id")).containsOnly(responses.getFirst().getBody().get("id"));
        assertThat(count("SELECT count(*) FROM payouts")).isEqualTo(1);
        assertThat(balance(account)).isEqualTo(999_600);
    }

    @Test
    void competingPayoutsNeverOverspend() throws Exception {
        String account = accountWith(1_000);
        AtomicInteger number = new AtomicInteger();

        // 50 different payouts of 300 each, with money for only 3
        var responses = allAtOnce(50, () -> requestPayout(account, "order-" + number.incrementAndGet(), 300, "asha@bank"));

        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 201).hasSize(3);
        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 409).hasSize(47);
        assertThat(balance(account)).isEqualTo(100);
    }

    @Test
    void aPayoutRefusedForLackOfMoneyCanBeRetriedWithTheSameKey() {
        String account = accountWith(100);
        assertThat(requestPayout(account, "order-1", 400, "asha@bank").getStatusCode().value()).isEqualTo(409);
        assertThat(count("SELECT count(*) FROM payouts")).isZero();

        post("/accounts/" + account + "/deposits", "top-up", Map.of("amountPaise", 500));

        assertThat(requestPayout(account, "order-1", 400, "asha@bank").getStatusCode().value()).isEqualTo(201);
        assertThat(balance(account)).isEqualTo(200);
    }

    @Test
    void repeatingADepositAddsTheMoneyOnce() throws Exception {
        String account = accountWith(0);

        var responses = allAtOnce(50, () -> post("/accounts/" + account + "/deposits", "dep-1", Map.of("amountPaise", 500)));

        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 201).hasSize(1);
        assertThat(responses).filteredOn(r -> r.getStatusCode().value() == 200).hasSize(49);
        assertThat(balance(account)).isEqualTo(500);
        assertThat(post("/accounts/" + account + "/deposits", "dep-1", Map.of("amountPaise", 900)).getStatusCode().value())
                .isEqualTo(422);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"amountPaise\": 0, \"destination\": \"a@bank\"}",
            "{\"amountPaise\": -5, \"destination\": \"a@bank\"}",
            "{\"amountPaise\": 10.5, \"destination\": \"a@bank\"}",
            "{\"amountPaise\": 99999999999999, \"destination\": \"a@bank\"}",
            "{\"destination\": \"a@bank\"}",
            "{\"amountPaise\": 100}",
            "{\"amountPaise\": 100, \"destination\": \"not an address\"}",
            "{\"amountPaise\": 100, \"destination\": \"a@bank\", \"amount\": 5}",
            "nonsense"})
    void badInputIsRejected(String body) {
        String account = accountWith(1_000);

        var response = http.post().uri("/accounts/" + account + "/payouts")
                .header("Idempotency-Key", "order-1").contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().toBodilessEntity();

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        assertThat(balance(account)).isEqualTo(1_000);
    }

    @Test
    void theIdempotencyKeyIsRequired() {
        String account = accountWith(1_000);

        assertThat(requestPayout(account, null, 400, "asha@bank").getStatusCode().value()).isEqualTo(400);
        assertThat(requestPayout(account, "k".repeat(101), 400, "asha@bank").getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void unknownAccountsAndPayoutsAreNotFound() {
        String nobody = UUID.randomUUID().toString();

        assertThat(get("/accounts/" + nobody).getStatusCode().value()).isEqualTo(404);
        assertThat(get("/accounts/" + nobody + "/ledger").getStatusCode().value()).isEqualTo(404);
        assertThat(get("/payouts/" + nobody).getStatusCode().value()).isEqualTo(404);
        assertThat(requestPayout(nobody, "order-1", 400, "a@bank").getStatusCode().value()).isEqualTo(404);
        assertThat(post("/accounts/" + nobody + "/deposits", "d", Map.of("amountPaise", 1)).getStatusCode().value())
                .isEqualTo(404);
    }
}
