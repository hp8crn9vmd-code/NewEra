PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS reserve_accounts (
    account_id TEXT PRIMARY KEY,
    credential_hash TEXT UNIQUE CHECK (credential_hash IS NULL OR length(credential_hash) = 64),
    expires_at INTEGER NOT NULL DEFAULT 0 CHECK (expires_at >= 0)
);

CREATE TABLE IF NOT EXISTS recharge_requests (
    request_id TEXT PRIMARY KEY,
    account_id TEXT NOT NULL REFERENCES reserve_accounts(account_id),
    created_at INTEGER NOT NULL,
    valid_until INTEGER NOT NULL CHECK (valid_until > created_at)
);

CREATE TABLE IF NOT EXISTS verified_rewards (
    transaction_id TEXT PRIMARY KEY,
    request_id TEXT NOT NULL UNIQUE REFERENCES recharge_requests(request_id),
    received_at INTEGER NOT NULL,
    reward_seconds INTEGER NOT NULL CHECK (reward_seconds = 43200)
);

-- The service must verify Google's signature, ad unit, reward, timestamp,
-- and request binding before inserting. Never expose direct SQL to clients.
CREATE TRIGGER IF NOT EXISTS reserve_credit
BEFORE INSERT ON verified_rewards
BEGIN
    SELECT CASE WHEN NOT EXISTS (
        SELECT 1 FROM recharge_requests r JOIN reserve_accounts a
        ON a.account_id = r.account_id
        WHERE r.request_id = NEW.request_id
          AND NEW.received_at BETWEEN r.created_at AND r.valid_until
          AND MAX(0, a.expires_at - NEW.received_at) <= 172800
    ) THEN RAISE(ABORT, 'invalid request or insufficient capacity') END;

    UPDATE reserve_accounts
    SET expires_at = MAX(expires_at, NEW.received_at) + NEW.reward_seconds
    WHERE account_id = (
        SELECT account_id FROM recharge_requests WHERE request_id = NEW.request_id
    );
END;
