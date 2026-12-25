# Design

## Goal

Move money out of an account exactly once from the client's point of view, whatever is repeated, raced, delayed or lost
along the way. Keep it small enough to read in one sitting.

## Where duplicates come from

1. **The client repeats a request**, because it timed out or a user clicked twice.
2. **Two workers process the same payout**, because the app runs in more than one copy.
3. **The bank's reply is lost**, so nobody knows whether to try again.

Each needs its own answer. An idempotency key only solves the first.

## Approaches considered

**PostgreSQL constraints and conditional updates (chosen).** The balance, the payout and the rules that protect them
live in one database, and change in one transaction. There is nothing extra to run or keep in sync.

**A Redis lock around each payout.** A lock can expire while its owner is still working, for example during a long
garbage-collection pause, and then two workers both believe they own the payout. The database rules would still be
needed, so the lock would add a moving part without removing one.

**Kafka between accepting and sending.** This suits many services reacting to the same event. Here, a table and
`SKIP LOCKED` do the job, and consumers would still have to handle repeated messages.

## Decisions

**Money is set aside when a payout is accepted.** If it were taken only after the bank paid, two payouts could be
accepted against the same money.

**The bank is called outside any transaction.** A slow bank would otherwise hold a database connection and row locks
for as long as it took to answer. The cost is that the app can crash between the bank call and saving the result, which
is why claims expire and why the bank's reference never changes.

**The payout ID is the bank reference.** It is created once and saved before the first call, so every retry sends the
same one.

**A timeout is not a failure.** Refunding after a timeout could give back money that also reached the bank account.
Unclear payouts are retried with a growing delay, then handed to a person with the money still set aside.

**A request refused for lack of money doesn't use up its key.** The whole transaction rolls back, so the client can add
money and send the same request again.

**Plain SQL instead of JPA.** The safety of this project is in a handful of SQL statements. Writing them out keeps them
visible, and avoids JPA's in-memory copy of a row going stale after a direct update.

**The database has the last word.** `CHECK (balance_paise >= 0)` and `UNIQUE (reference_id, type)` on the ledger would
stop an overspend or a second refund even if the code above them had a bug.

## Left out

Login, a frontend, real bank integration, several currencies and an admin endpoint for `NEEDS_REVIEW`.
