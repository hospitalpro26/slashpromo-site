-- Independent account-bound Exam Preparation grants. Existing book grants remain unchanged.
CREATE TABLE IF NOT EXISTS exam_preparation_access (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 status TEXT NOT NULL CHECK(status IN ('issued','pending','approved','revoked')),
 code_hash TEXT UNIQUE,
 revision INTEGER NOT NULL CHECK(revision>0),
 updated_at TEXT NOT NULL,
 updated_by TEXT NOT NULL REFERENCES accounts(id),
 CHECK((status='issued' AND code_hash IS NOT NULL) OR (status<>'issued' AND code_hash IS NULL))
);
CREATE INDEX IF NOT EXISTS exam_preparation_review ON exam_preparation_access(status,account_id);
