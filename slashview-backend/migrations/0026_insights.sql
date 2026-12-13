-- Apply to the Slashview authentication database only. No historical backfill.
-- An absent preference is off. Preserve revision on withdrawal to reject stale devices.
CREATE TABLE IF NOT EXISTS insights_preferences (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 mode TEXT NOT NULL CHECK (mode IN ('off','basic','study')),
 revision INTEGER NOT NULL CHECK(revision>=1),
 enabled_at TEXT, last_login TEXT, last_active TEXT, last_sync TEXT, version INTEGER
);
-- Only allowlisted, per-day section totals. No titles, search strings, answers or coordinates.
CREATE TABLE IF NOT EXISTS insights_daily (
 account_id TEXT NOT NULL REFERENCES insights_preferences(account_id) ON DELETE CASCADE,
 revision INTEGER NOT NULL,
 day TEXT NOT NULL,
 section TEXT NOT NULL,
 seconds INTEGER NOT NULL DEFAULT 0,
 opens INTEGER NOT NULL DEFAULT 0,
 attempts INTEGER NOT NULL DEFAULT 0,
 correct INTEGER NOT NULL DEFAULT 0,
 completed INTEGER NOT NULL DEFAULT 0,
 downloads INTEGER NOT NULL DEFAULT 0,
 failures INTEGER NOT NULL DEFAULT 0,
 PRIMARY KEY(account_id,day,section)
);
CREATE INDEX IF NOT EXISTS insights_daily_day ON insights_daily(day,account_id);
-- A new per-write marker lets one transaction merge a batch exactly once.
CREATE TABLE IF NOT EXISTS insights_receipts (
 account_id TEXT NOT NULL REFERENCES insights_preferences(account_id) ON DELETE CASCADE,
 revision INTEGER NOT NULL,
 batch TEXT NOT NULL, marker TEXT NOT NULL, day TEXT NOT NULL,
 PRIMARY KEY(account_id,batch)
);
CREATE INDEX IF NOT EXISTS insights_receipts_day ON insights_receipts(day);
