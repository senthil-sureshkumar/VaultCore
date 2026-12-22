-- Money is stored as BIGINT minor units (paise/cents). No decimals, no rounding.
CREATE TABLE accounts (
    id             UUID PRIMARY KEY,
    owner_id       UUID        REFERENCES users (id),
    account_number VARCHAR(34) NOT NULL,
    currency       CHAR(3)     NOT NULL,
    status         VARCHAR(10) NOT NULL DEFAULT 'ACTIVE',
    cached_balance BIGINT      NOT NULL DEFAULT 0,
    is_system      BOOLEAN     NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_accounts_number UNIQUE (account_number),
    CONSTRAINT ck_accounts_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    -- Last line of defence against overdrafts, even if application code has a bug.
    -- System accounts (the bank's own funding account) are allowed to go negative.
    CONSTRAINT ck_accounts_balance CHECK (is_system OR cached_balance >= 0),
    CONSTRAINT ck_accounts_owner CHECK (is_system OR owner_id IS NOT NULL)
);

CREATE INDEX idx_accounts_owner ON accounts (owner_id);

-- The bank's funding account. Deposits debit this account and credit the customer.
INSERT INTO accounts (id, owner_id, account_number, currency, is_system)
VALUES ('00000000-0000-0000-0000-000000000001', NULL, 'SYSTEM-INR-0001', 'INR', TRUE);
