CREATE TABLE IF NOT EXISTS activity (installation TEXT PRIMARY KEY, device TEXT NOT NULL CHECK(device IN ('HP','TV')), version TEXT NOT NULL, seen INTEGER NOT NULL);
CREATE INDEX IF NOT EXISTS last_activity ON activity(seen);
