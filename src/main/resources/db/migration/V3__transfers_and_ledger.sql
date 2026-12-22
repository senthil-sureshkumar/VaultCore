CREATE TABLE transfers (
    id              UUID PRIMARY KEY,
    idempotency_key VARCHAR(100) NOT NULL,
    initiated_by    UUID         NOT NULL REFERENCES users (id),
    -- Hash of the request body: same key + different body must be rejected.
    request_hash    VARCHAR(64)  NOT NULL,
    from_account_id UUID         NOT NULL REFERENCES accounts (id),
    to_account_id   UUID         NOT NULL REFERENCES accounts (id),
    amount          BIGINT       NOT NULL,
    currency        CHAR(3)      NOT NULL,
    status          VARCHAR(10)  NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT ck_transfers_amount CHECK (amount > 0),
    CONSTRAINT ck_transfers_status CHECK (status IN ('COMPLETED', 'FAILED')),
    CONSTRAINT ck_transfers_distinct_accounts CHECK (from_account_id <> to_account_id),
    -- The database itself guarantees a key can only be used once per user.
    CONSTRAINT uq_transfers_idempotency UNIQUE (initiated_by, idempotency_key)
);

CREATE INDEX idx_transfers_from ON transfers (from_account_id);
CREATE INDEX idx_transfers_to ON transfers (to_account_id);

CREATE TABLE ledger_entries (
    id          BIGSERIAL PRIMARY KEY,
    transfer_id UUID        NOT NULL REFERENCES transfers (id),
    account_id  UUID        NOT NULL REFERENCES accounts (id),
    direction   VARCHAR(6)  NOT NULL,
    amount      BIGINT      NOT NULL,
    currency    CHAR(3)     NOT NULL,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ck_ledger_direction CHECK (direction IN ('DEBIT', 'CREDIT')),
    CONSTRAINT ck_ledger_amount CHECK (amount > 0)
);

-- Serves transaction history: one account, newest first, keyset/offset pagination.
CREATE INDEX idx_ledger_account_history ON ledger_entries (account_id, created_at DESC, id DESC);
CREATE INDEX idx_ledger_transfer ON ledger_entries (transfer_id);

-- Append-only enforcement, reused by the audit log in V4.
CREATE FUNCTION forbid_update_delete() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION '% is append-only: % is not allowed', TG_TABLE_NAME, TG_OP;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_ledger_append_only
    BEFORE UPDATE OR DELETE ON ledger_entries
    FOR EACH ROW EXECUTE FUNCTION forbid_update_delete();
