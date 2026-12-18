-- Account-specific exceptions to the single Exam Preparation grant.
-- This policy has its own revision so rotating a code cannot overwrite permissions.
CREATE TABLE IF NOT EXISTS exam_member_policy (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 blocked TEXT NOT NULL DEFAULT '[]' CHECK(json_valid(blocked) AND json_type(blocked)='array'),
 copy_mcq INTEGER NOT NULL DEFAULT 0 CHECK(copy_mcq IN (0,1)),
 whatsapp_mcq INTEGER NOT NULL DEFAULT 0 CHECK(whatsapp_mcq IN (0,1)),
 revision INTEGER NOT NULL CHECK(revision>0),
 updated_at TEXT NOT NULL,
 updated_by TEXT NOT NULL REFERENCES accounts(id)
);

-- Preserve explicit historical bans, including changes made during the Worker rollout.
-- An owner save supersedes the fallback, even if the saved list is empty.
-- Prior approvals and unredeemed child codes cannot open the new gate.
CREATE VIEW IF NOT EXISTS exam_legacy_blocks AS
SELECT a.id AS account_id, (
 SELECT json_group_array(value) FROM json_each(json_array(
  CASE WHEN EXISTS(SELECT 1 FROM short_case_access WHERE account_id=a.id AND status='revoked') THEN 'short-cases' END,
  CASE WHEN EXISTS(SELECT 1 FROM long_case_access WHERE account_id=a.id AND status='revoked') THEN 'long-cases' END,
  CASE WHEN EXISTS(SELECT 1 FROM oxford_clinical_access WHERE account_id=a.id AND status='revoked') THEN 'oxford-clinical' END,
  CASE WHEN EXISTS(SELECT 1 FROM cmdt_2026_access WHERE account_id=a.id AND status='revoked') THEN 'cmdt-2026' END,
  CASE WHEN EXISTS(SELECT 1 FROM davidson_24_access WHERE account_id=a.id AND status='revoked') THEN 'davidson-24' END,
  CASE WHEN EXISTS(SELECT 1 FROM toacs_tips_access WHERE account_id=a.id AND status='revoked') THEN 'toacs-tips' END
 )) WHERE value IS NOT NULL
) AS blocked FROM accounts a;
