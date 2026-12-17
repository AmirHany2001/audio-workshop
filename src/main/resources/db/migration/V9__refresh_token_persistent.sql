-- S1-26: "remember me". A persistent login lives 14 days (cookie with Max-Age); a session login has a cookie that the
-- browser drops when it closes, and a shorter lifetime in the database. Existing rows were all persistent.
ALTER TABLE refresh_tokens ADD COLUMN persistent BOOLEAN NOT NULL DEFAULT TRUE;
