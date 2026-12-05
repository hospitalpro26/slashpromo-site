CREATE TABLE IF NOT EXISTS registration_policy (
 id INTEGER PRIMARY KEY CHECK(id=1),
 email_enabled INTEGER NOT NULL CHECK(email_enabled IN (0,1)),
 updated_by TEXT NOT NULL REFERENCES accounts(id),
 updated_at TEXT NOT NULL
);

-- Form accounts have a separate sign-in namespace. A claimed email never links
-- a form registration to a Google identity, its sessions or its book grants.
CREATE TABLE IF NOT EXISTS manual_registrations (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 email TEXT NOT NULL UNIQUE COLLATE NOCASE
);
CREATE VIEW IF NOT EXISTS membership_accounts AS
 SELECT a.id,a.name,COALESCE(m.email,a.email) AS email,a.status,a.email_verified_at,
  a.approved_at,a.trial_until,a.paid_until,a.created_at,
  m.account_id IS NOT NULL AS manual_request,
  (m.account_id IS NOT NULL OR a.email_verified_at IS NOT NULL) AS eligible_for_approval
 FROM accounts a LEFT JOIN manual_registrations m ON m.account_id=a.id;
