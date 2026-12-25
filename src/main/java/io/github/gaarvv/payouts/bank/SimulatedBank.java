package io.github.gaarvv.payouts.bank;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.stereotype.Component;

/**
 * A pretend bank, so failures can be triggered on purpose. The destination decides what happens:
 *
 * <ul>
 *   <li>{@code refuse@bank}: the transfer is refused
 *   <li>{@code lost-reply@bank}: the money moves, but the first reply never arrives
 *   <li>{@code down@bank}: never answers, and no money moves
 *   <li>anything else: the transfer works
 * </ul>
 *
 * It remembers references in memory only, so it forgets them when the app restarts. A real bank wouldn't.
 */
@Component
public class SimulatedBank implements BankClient {

    private final Map<UUID, BankResult> answers = new ConcurrentHashMap<>();
    private final Map<UUID, AtomicInteger> transfers = new ConcurrentHashMap<>();

    @Override
    public BankResult send(UUID reference, String destination, long amountPaise) {
        if (destination.equals("down@bank")) {
            throw new BankTimeoutException("The bank did not answer");
        }
        boolean[] firstTime = {false};
        BankResult answer = answers.computeIfAbsent(reference, ref -> {
            firstTime[0] = true;
            if (destination.equals("refuse@bank")) {
                return BankResult.REFUSED;
            }
            transfers.computeIfAbsent(ref, r -> new AtomicInteger()).incrementAndGet();
            return BankResult.PAID;
        });
        if (firstTime[0] && destination.equals("lost-reply@bank")) {
            throw new BankTimeoutException("The money moved, but the reply was lost");
        }
        return answer;
    }

    /** How many times money really moved for this reference. */
    public int transfersFor(UUID reference) {
        AtomicInteger count = transfers.get(reference);
        return count == null ? 0 : count.get();
    }
}
