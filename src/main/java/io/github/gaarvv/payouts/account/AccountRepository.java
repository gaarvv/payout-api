package io.github.gaarvv.payouts.account;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.gaarvv.payouts.account.LedgerEntry.Type;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private final JdbcClient jdbc;

    AccountRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Account create(String ownerName) {
        return jdbc.sql("INSERT INTO accounts (id, owner_name) VALUES (:id, :owner) RETURNING *")
                .param("id", UUID.randomUUID()).param("owner", ownerName)
                .query(Account.class).single();
    }

    public Optional<Account> find(UUID id) {
        return jdbc.sql("SELECT * FROM accounts WHERE id = :id").param("id", id).query(Account.class).optional();
    }

    /** Oldest first. */
    List<LedgerEntry> ledger(UUID accountId) {
        return jdbc.sql("SELECT * FROM ledger_entries WHERE account_id = :id ORDER BY id")
                .param("id", accountId).query(LedgerEntry.class).list();
    }

    /** Saves the deposit, or returns empty if this account has already used the key. */
    Optional<Deposit> insertDeposit(UUID accountId, String idempotencyKey, long amountPaise) {
        return jdbc.sql("""
                        INSERT INTO deposits (id, account_id, idempotency_key, amount_paise)
                        VALUES (:id, :account, :key, :amount)
                        ON CONFLICT (account_id, idempotency_key) DO NOTHING
                        RETURNING *""")
                .param("id", UUID.randomUUID()).param("account", accountId)
                .param("key", idempotencyKey).param("amount", amountPaise)
                .query(Deposit.class).optional();
    }

    Deposit depositByKey(UUID accountId, String idempotencyKey) {
        return jdbc.sql("SELECT * FROM deposits WHERE account_id = :account AND idempotency_key = :key")
                .param("account", accountId).param("key", idempotencyKey)
                .query(Deposit.class).single();
    }

    /** Adds money and writes the ledger row for it. Call it inside a transaction. */
    public void credit(UUID accountId, long amountPaise, Type type, UUID referenceId) {
        long balance = jdbc.sql("""
                        UPDATE accounts SET balance_paise = balance_paise + :amount
                        WHERE id = :id RETURNING balance_paise""")
                .param("amount", amountPaise).param("id", accountId)
                .query(Long.class).single();
        addLedgerEntry(accountId, type, referenceId, amountPaise, balance);
    }

    /**
     * Takes money out if there is enough, and writes the ledger row for it. Call it inside a transaction.
     *
     * <p>The check and the change are one statement. Reading the balance first and updating it afterwards would let
     * two requests both see the same money and both spend it.
     *
     * @return false if the balance was too low, in which case nothing changed
     */
    public boolean debit(UUID accountId, long amountPaise, Type type, UUID referenceId) {
        Optional<Long> balance = jdbc.sql("""
                        UPDATE accounts SET balance_paise = balance_paise - :amount
                        WHERE id = :id AND balance_paise >= :amount RETURNING balance_paise""")
                .param("amount", amountPaise).param("id", accountId)
                .query(Long.class).optional();
        balance.ifPresent(b -> addLedgerEntry(accountId, type, referenceId, -amountPaise, b));
        return balance.isPresent();
    }

    private void addLedgerEntry(UUID accountId, Type type, UUID referenceId, long amountPaise, long balanceAfter) {
        jdbc.sql("""
                        INSERT INTO ledger_entries (account_id, type, reference_id, amount_paise, balance_after_paise)
                        VALUES (:account, :type, :reference, :amount, :balance)""")
                .param("account", accountId).param("type", type.name()).param("reference", referenceId)
                .param("amount", amountPaise).param("balance", balanceAfter)
                .update();
    }
}
