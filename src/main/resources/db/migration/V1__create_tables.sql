-- All money is in paise (1 rupee = 100 paise), stored as whole numbers. Never use floating point for money.

CREATE TABLE accounts (
    id            uuid        PRIMARY KEY,
    owner_name    text        NOT NULL,
    -- The last line of defence: even a bug in the code can't take a balance below zero.
    balance_paise bigint      NOT NULL DEFAULT 0 CHECK (balance_paise >= 0),
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE deposits (
    id              uuid        PRIMARY KEY,
    account_id      uuid        NOT NULL REFERENCES accounts (id),
    idempotency_key text        NOT NULL,
    amount_paise    bigint      NOT NULL CHECK (amount_paise > 0),
    created_at      timestamptz NOT NULL DEFAULT now(),
    UNIQUE (account_id, idempotency_key)
);

CREATE TABLE payouts (
    id              uuid        PRIMARY KEY,
    account_id      uuid        NOT NULL REFERENCES accounts (id),
    idempotency_key text        NOT NULL,
    amount_paise    bigint      NOT NULL CHECK (amount_paise > 0),
    destination     text        NOT NULL,
    status          text        NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'PROCESSING', 'PAID', 'FAILED', 'NEEDS_REVIEW')),
    attempts        int         NOT NULL DEFAULT 0,
    -- When a worker may next pick this payout up. While one is working on it, this is when its claim runs out.
    available_at    timestamptz NOT NULL DEFAULT now(),
    failure_reason  text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now(),
    -- This is what makes a repeated request create one payout, however many arrive at once.
    UNIQUE (account_id, idempotency_key)
);

-- Workers only look for unfinished payouts, so only those are indexed.
CREATE INDEX payouts_to_process ON payouts (available_at) WHERE status IN ('PENDING', 'PROCESSING');

-- One row for every change to a balance. Rows are only ever added.
CREATE TABLE ledger_entries (
    id                  bigint      GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id          uuid        NOT NULL REFERENCES accounts (id),
    type                text        NOT NULL CHECK (type IN ('DEPOSIT', 'PAYOUT', 'REFUND')),
    -- The deposit or payout that caused the change.
    reference_id        uuid        NOT NULL,
    -- Positive when money comes in, negative when it goes out.
    amount_paise        bigint      NOT NULL,
    balance_after_paise bigint      NOT NULL,
    created_at          timestamptz NOT NULL DEFAULT now(),
    -- A payout can be taken once and refunded once, never twice.
    UNIQUE (reference_id, type)
);

CREATE INDEX ledger_entries_by_account ON ledger_entries (account_id, id);
