-- Separate per-reader book approval. Store only digests of unused personal codes.
CREATE TABLE IF NOT EXISTS short_case_access (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 status TEXT NOT NULL CHECK(status IN ('issued','pending','approved','revoked')),
 code_hash TEXT UNIQUE,
 revision INTEGER NOT NULL CHECK(revision>0),
 updated_at TEXT NOT NULL,
 updated_by TEXT NOT NULL REFERENCES accounts(id),
 CHECK((status='issued' AND code_hash IS NOT NULL) OR (status<>'issued' AND code_hash IS NULL))
);
CREATE INDEX IF NOT EXISTS short_case_review ON short_case_access(status,account_id);

-- Private chapter bytes are loaded directly into the Slashview database.
CREATE TABLE IF NOT EXISTS short_case_content_chunks (
 version TEXT NOT NULL,
 part INTEGER NOT NULL CHECK(part>=0),
 data TEXT NOT NULL,
 byte_count INTEGER NOT NULL CHECK(byte_count>0 AND byte_count<=49152),
 PRIMARY KEY(version,part)
) WITHOUT ROWID;
CREATE TABLE IF NOT EXISTS short_case_content (
 file TEXT PRIMARY KEY,
 version TEXT NOT NULL,
 parts INTEGER NOT NULL CHECK(parts>0),
 byte_count INTEGER NOT NULL CHECK(byte_count>0)
);
