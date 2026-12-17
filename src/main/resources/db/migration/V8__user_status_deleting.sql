-- S1-25: an account being deleted is first closed (DELETING), then its files are removed, then its row. The extra
-- status lets a recovery job finish a deletion that was interrupted, without confusing it with an admin suspension.
ALTER TABLE users DROP CONSTRAINT users_status_check;
ALTER TABLE users ADD CONSTRAINT users_status_check CHECK (status IN ('ACTIVE','SUSPENDED','DELETING'));
