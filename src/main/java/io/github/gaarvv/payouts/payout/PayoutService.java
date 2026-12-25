package io.github.gaarvv.payouts.payout;

import java.util.Optional;
import java.util.UUID;

import io.github.gaarvv.payouts.account.AccountRepository;
import io.github.gaarvv.payouts.account.LedgerEntry.Type;
import io.github.gaarvv.payouts.web.ApiException;
import io.github.gaarvv.payouts.web.Outcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Accepts payout requests. Sending the money happens later, in {@link PayoutWorker}. */
@Service
public class PayoutService {

    private final AccountRepository accounts;
    private final PayoutRepository payouts;

    PayoutService(AccountRepository accounts, PayoutRepository payouts) {
        this.accounts = accounts;
        this.payouts = payouts;
    }

    /**
     * Records a payout and sets its money aside, once per idempotency key.
     *
     * <p>Both happen in one transaction. If the balance is too low, the exception rolls the payout back as well, so
     * the client can add money and try again with the same key.
     */
    @Transactional
    public Outcome<Payout> request(UUID accountId, String idempotencyKey, long amountPaise, String destination) {
        accounts.find(accountId).orElseThrow(() -> ApiException.notFound("account", accountId));

        Optional<Payout> created = payouts.insert(accountId, idempotencyKey, amountPaise, destination);
        if (created.isEmpty()) {
            Payout existing = payouts.byKey(accountId, idempotencyKey);
            if (existing.amountPaise() != amountPaise || !existing.destination().equals(destination)) {
                throw ApiException.keyReused();
            }
            return Outcome.repeated(existing);
        }

        if (!accounts.debit(accountId, amountPaise, Type.PAYOUT, created.get().id())) {
            throw ApiException.notEnoughMoney();
        }
        return Outcome.created(created.get());
    }

    public Payout get(UUID id) {
        return payouts.find(id).orElseThrow(() -> ApiException.notFound("payout", id));
    }
}
