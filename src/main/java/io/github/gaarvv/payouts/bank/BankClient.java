package io.github.gaarvv.payouts.bank;

import java.util.UUID;

/** Whoever actually moves the money. */
public interface BankClient {

    /**
     * Sends money to a destination.
     *
     * <p>The reference identifies the transfer. Sending the same reference again must not move money again: the bank
     * answers with what happened the first time. Every safe retry in this project depends on that promise.
     *
     * @throws BankTimeoutException when no answer came back, so the money may or may not have moved
     */
    BankResult send(UUID reference, String destination, long amountPaise);

    enum BankResult { PAID, REFUSED }

    class BankTimeoutException extends RuntimeException {
        public BankTimeoutException(String message) {
            super(message);
        }
    }
}
