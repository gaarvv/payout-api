package io.github.gaarvv.payouts.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.gaarvv.payouts.account.LedgerEntry.Type;
import io.github.gaarvv.payouts.web.ApiException;
import io.github.gaarvv.payouts.web.Outcome;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accounts;

    AccountService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    public Account create(String ownerName) {
        return accounts.create(ownerName);
    }

    public Account get(UUID id) {
        return accounts.find(id).orElseThrow(() -> ApiException.notFound("account", id));
    }

    public List<LedgerEntry> ledger(UUID accountId) {
        get(accountId);
        return accounts.ledger(accountId);
    }

    /** Adds money once per idempotency key. Works the same way as PayoutService.request. */
    @Transactional
    public Outcome<Deposit> deposit(UUID accountId, String idempotencyKey, long amountPaise) {
        get(accountId);

        Optional<Deposit> created = accounts.insertDeposit(accountId, idempotencyKey, amountPaise);
        if (created.isEmpty()) {
            Deposit existing = accounts.depositByKey(accountId, idempotencyKey);
            if (existing.amountPaise() != amountPaise) {
                throw ApiException.keyReused();
            }
            return Outcome.repeated(existing);
        }

        accounts.credit(accountId, amountPaise, Type.DEPOSIT, created.get().id());
        return Outcome.created(created.get());
    }
}
