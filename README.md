# Payout API

[![Tests](https://github.com/gaarvv/payout-api/actions/workflows/tests.yml/badge.svg)](https://github.com/gaarvv/payout-api/actions/workflows/tests.yml)

An API that pays money out of an account **once**, even when requests repeat, race each other or time out.

**[Try the live demo](https://payout-api-xv6b.onrender.com)**: send 100 identical requests from your browser and watch the money move a single time. It runs on a free server that sleeps when nobody is using it, so the first visit can take a minute or more.

[![The demo after 100 identical requests: one payout](docs/demo.png)](https://payout-api-xv6b.onrender.com)

Built with Java 21, Spring Boot 4 and PostgreSQL. The bank is simulated, so every failure can be triggered on purpose.

## What it handles

| What goes wrong | What happens |
|---|---|
| The client sends the same request twice | The second call returns the first payout |
| The same request ID arrives with a different amount | Rejected with `422` |
| 200 identical requests arrive together | One payout is created |
| Several payouts compete for the last of the balance | Only what the balance covers is accepted |
| Two workers reach for the same payout | One claims it, the other moves on |
| A worker crashes halfway | Its claim runs out and another worker takes over |
| The bank pays, but its reply is lost | The retry uses the same reference, so nothing is paid twice |
| The bank refuses | The money goes back to the balance, once |
| The bank never answers | The payout is parked for a person to check, and is not refunded |

Each row has a test that runs against a real PostgreSQL.

## Run it

You need Docker.

```bash
docker compose up --build
```

Open [localhost:8080](http://localhost:8080) for the demo page, or use the API directly.

Create an account, add ₹1,000 and pay out ₹400. Amounts are in paise, so ₹1 is `100`.

```bash
ACCOUNT=$(curl -s localhost:8080/accounts -H 'Content-Type: application/json' \
  -d '{"ownerName": "Asha"}' | sed 's/.*"id":"\([^"]*\)".*/\1/')

curl -s localhost:8080/accounts/$ACCOUNT/deposits -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: deposit-1' -d '{"amountPaise": 100000}'

curl -s localhost:8080/accounts/$ACCOUNT/payouts -H 'Content-Type: application/json' \
  -H 'Idempotency-Key: payout-1' -d '{"amountPaise": 40000, "destination": "asha@bank"}'
```

Run the last command again: you get the same payout back, and the balance doesn't change. Then look at every balance change:

```bash
curl -s localhost:8080/accounts/$ACCOUNT/ledger
```

### Make it fail

The destination tells the simulated bank what to do:

| Destination | What the bank does |
|---|---|
| `refuse@bank` | Refuses the transfer |
| `lost-reply@bank` | Moves the money, but its first reply never arrives |
| `down@bank` | Never answers |
| anything else, such as `asha@bank` | Pays |

## API

| Endpoint | What it does |
|---|---|
| `POST /accounts` | Creates an account |
| `GET /accounts/{id}` | Shows an account and its balance |
| `POST /accounts/{id}/deposits` | Adds money. Needs an `Idempotency-Key` header |
| `POST /accounts/{id}/payouts` | Requests a payout. Needs an `Idempotency-Key` header |
| `GET /payouts/{id}` | Shows a payout and its status |
| `GET /accounts/{id}/ledger` | Lists every change to the balance |

Deposits and payouts return `201` the first time and `200` for a repeat.

## How it works

A payout is accepted first and sent to the bank afterwards, by a background worker.

```mermaid
stateDiagram-v2
    [*] --> PENDING: request accepted, money set aside
    PENDING --> PROCESSING: a worker claims it
    PROCESSING --> PAID: bank paid
    PROCESSING --> FAILED: bank refused, money returned
    PROCESSING --> PENDING: no clear answer, try later
    PROCESSING --> NEEDS_REVIEW: still unclear after 5 tries
```

PostgreSQL does the hard part. Four rules keep the money safe:

1. **One payout per key.** A unique constraint on account and key means only one of many identical requests can insert a row.
2. **Check and change together.** `UPDATE accounts SET balance = balance - 400 WHERE balance >= 400` can't overspend, because no other request can get in between the check and the change.
3. **One owner at a time.** Workers claim payouts with `FOR UPDATE SKIP LOCKED`, and a claim expires if its worker crashes.
4. **Never guess about money.** A timeout doesn't mean the transfer failed, so a timeout never triggers a refund.

[docs/design.md](docs/design.md) explains the choices, and [docs/reading-guide.md](docs/reading-guide.md) walks through the code.

## Run the tests

You need Java 21, and Docker running.

```bash
./mvnw test
```

## Limits

- There is no login, so anyone who can reach the API can use it. The live demo gets away with it because its money is pretend and its data is wiped on every restart.
- It depends on the bank recognising a repeated reference. Without that, a lost reply can't be retried safely.
- The simulated bank forgets past transfers when the app restarts.
- Payouts in `NEEDS_REVIEW` have to be settled by hand in the database, because there is no admin endpoint.
- The live demo keeps its database inside the app's container, to run on one free server. See [demo/Dockerfile](demo/Dockerfile). Real data needs a separate, backed-up database.
- It uses a single currency, and the ledger endpoint has no paging.
