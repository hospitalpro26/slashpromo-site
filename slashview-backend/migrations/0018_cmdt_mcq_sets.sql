CREATE TABLE IF NOT EXISTS cmdt_mcq_sets (
 system TEXT NOT NULL,
 version INTEGER NOT NULL CHECK(version>0),
 position INTEGER NOT NULL CHECK(position>0),
 payload TEXT NOT NULL CHECK(json_valid(payload)),
 PRIMARY KEY(system,version,position)
);
