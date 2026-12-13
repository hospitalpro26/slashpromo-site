-- One account-level exception. No row or a revoked grant follows the global policy.
CREATE TABLE IF NOT EXISTS screenshot_members (
    account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
    allowed INTEGER NOT NULL CHECK (allowed IN (0,1)),
    updated_by TEXT NOT NULL REFERENCES accounts(id),
    updated_at TEXT NOT NULL
);
