-- Authorization metadata only. Never store patient records or certificate contents here.
CREATE TABLE IF NOT EXISTS mlc_hospitals (
 id TEXT PRIMARY KEY,
 name TEXT NOT NULL COLLATE NOCASE,
 district TEXT NOT NULL COLLATE NOCASE,
 heading TEXT NOT NULL,
 phone TEXT NOT NULL DEFAULT '',
 template_id TEXT NOT NULL CHECK(template_id='sindh-provisional-v1'),
 reference_prefix TEXT NOT NULL,
 created_by TEXT,
 created_at TEXT NOT NULL,
 UNIQUE(name,district,template_id)
);
INSERT OR IGNORE INTO mlc_hospitals(id,name,district,heading,phone,template_id,reference_prefix,created_by,created_at)
VALUES ('taluka-lakhi-ghulam-shah','Taluka Hospital Lakhi Ghulam Shah','Shikarpur','OFFICE OF THE CASUALTY MEDICAL OFFICER','0726 573044','sindh-provisional-v1','CMO/THL/',NULL,'2026-12-03T00:00:00.000Z');
CREATE TABLE IF NOT EXISTS mlc_profiles (
 account_id TEXT PRIMARY KEY REFERENCES accounts(id) ON DELETE CASCADE,
 enabled INTEGER NOT NULL DEFAULT 0 CHECK(enabled IN (0,1)),
 revision INTEGER NOT NULL CHECK(revision>=1),
 profile_json TEXT NOT NULL,
 updated_by TEXT NOT NULL REFERENCES accounts(id),
 updated_at TEXT NOT NULL,
 change_id TEXT NOT NULL UNIQUE
);
CREATE TABLE IF NOT EXISTS mlc_audit (
 id TEXT PRIMARY KEY,
 account_id TEXT NOT NULL REFERENCES accounts(id),
 owner_id TEXT NOT NULL REFERENCES accounts(id),
 action TEXT NOT NULL CHECK(action IN ('assign','suspend')),
 revision INTEGER NOT NULL,
 created_at TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS mlc_audit_account ON mlc_audit(account_id,created_at);
