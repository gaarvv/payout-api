# Reading guide

Read the files in this order. It takes about 30 minutes.

1. **[V1__create_tables.sql](../src/main/resources/db/migration/V1__create_tables.sql).** Start with the `UNIQUE` and
   `CHECK` constraints. Most of the guarantees are here.
2. **[PayoutService.request](../src/main/java/io/github/gaarvv/payouts/payout/PayoutService.java).** What happens when a
   payout is asked for: insert the payout, then take the money, in one transaction.
3. **[AccountRepository.debit](../src/main/java/io/github/gaarvv/payouts/account/AccountRepository.java).** The one
   statement that prevents overspending.
4. **[PayoutRepository](../src/main/java/io/github/gaarvv/payouts/payout/PayoutRepository.java).** `claimNext`, `finish`
   and `release` are the only ways a payout changes status.
5. **[PayoutWorker](../src/main/java/io/github/gaarvv/payouts/payout/PayoutWorker.java) and
   [PayoutSettlement](../src/main/java/io/github/gaarvv/payouts/payout/PayoutSettlement.java).** Calling the bank, and
   what each answer leads to.
6. **[The tests](../src/test/java/io/github/gaarvv/payouts).** The test names describe the behaviour.

The demo page is in [static](../src/main/resources/static). It's plain HTML, CSS and JavaScript that calls the same API as
everyone else, so you can skip it if you're here for the backend.

## Try breaking it

Make one change, run `./mvnw test`, see which test fails and work out why. Then undo it.

- In `AccountRepository.debit`, remove `AND balance_paise >= :amount`.
- In `PayoutRepository.claimNext`, remove `FOR UPDATE SKIP LOCKED`.
- In `PayoutRepository.finish`, remove `AND status = 'PROCESSING'`.
- In `PayoutWorker.process`, send `UUID.randomUUID()` to the bank instead of `payout.id()`.
- In `PayoutWorker.process`, call `settlement.refused` after a timeout instead of `settlement.unclear`.

## Questions worth being able to answer

**Why isn't it enough to check whether the key exists, then insert?**
Two requests can both check before either inserts. The unique constraint makes the database decide.

**What does the second of two identical requests do while the first is still running?**
Its insert waits for the first transaction. If that commits, the insert does nothing and the existing payout is returned.
If it rolls back, the insert goes ahead.

**What if the app crashes after the bank pays, but before that is saved?**
The payout stays `PROCESSING` until its claim runs out. Another worker sends the same reference, the bank answers "already
paid", and the payout becomes `PAID`.

**Why does `release` compare `attempts`, when `finish` doesn't?**
`release` gives up a claim, so it must only give up its own. `finish` records the bank's final answer, which is the same
whichever worker heard it.

**Is this "exactly once"?**
Not strictly. The bank may be called more than once. The effect happens once, because the bank ignores a repeated
reference.

**What would change with much more traffic?**
Requests for one account queue up on its balance row, so a very busy account would be the first bottleneck. Workers can be
added freely, because `SKIP LOCKED` keeps them out of each other's way.
