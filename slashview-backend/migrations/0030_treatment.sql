-- Run once, before the new Worker. NULL preserves pre-existing policies.
ALTER TABLE exam_member_policy ADD COLUMN treatment TEXT
 CHECK(treatment IS NULL OR (json_valid(treatment) AND json_type(treatment)='object'));

-- Store the reviewed private study material separately from public code and app assets.
CREATE TABLE IF NOT EXISTS treatment_packs (
 system TEXT PRIMARY KEY,
 edition TEXT NOT NULL,
 cards TEXT NOT NULL CHECK(json_valid(cards) AND json_type(cards)='array' AND json_array_length(cards)>0)
);
