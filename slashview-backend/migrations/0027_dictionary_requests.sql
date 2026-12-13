-- Aggregate editorial suggestions only. There is no link to accounts, sessions or devices.
CREATE TABLE IF NOT EXISTS dictionary_requests (
 term TEXT PRIMARY KEY CHECK(length(term) BETWEEN 3 AND 60),
 reports INTEGER NOT NULL DEFAULT 1 CHECK(reports>0),
 last_day TEXT NOT NULL,
 state TEXT NOT NULL DEFAULT 'new' CHECK(state IN ('new','planned','added','dismissed'))
);
CREATE INDEX IF NOT EXISTS dictionary_requests_queue ON dictionary_requests(state, reports DESC, last_day DESC, term);
CREATE INDEX IF NOT EXISTS dictionary_requests_age ON dictionary_requests(last_day);
-- Random retry IDs have no term or sender attached.
CREATE TABLE IF NOT EXISTS dictionary_request_receipts (
 receipt TEXT PRIMARY KEY,
 marker TEXT NOT NULL,
 expires_day TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS dictionary_receipts_age ON dictionary_request_receipts(expires_day);
