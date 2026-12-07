-- V2: refresh tokens. Source of truth: docs/schema-design.md (section 3), with one addition (rotated_at).
-- The email_tokens table is created later, in the migration of the task that needs it (S1-6).

CREATE TABLE refresh_tokens (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  token_hash  VARCHAR(64) NOT NULL UNIQUE CHECK (char_length(token_hash) = 64),  -- SHA-256 hex of the random token
  family_id   UUID        NOT NULL,           -- every token issued from one login shares it (reuse detection)
  expires_at  TIMESTAMPTZ NOT NULL,
  rotated_at  TIMESTAMPTZ,                    -- set when the token was exchanged for a new one (grace window)
  revoked_at  TIMESTAMPTZ,                    -- set on logout or when reuse is detected (the token is dead)
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_refresh_tokens_user   ON refresh_tokens (user_id);
CREATE INDEX ix_refresh_tokens_family ON refresh_tokens (family_id);
CREATE INDEX ix_refresh_tokens_expiry ON refresh_tokens (expires_at);   -- for the cleanup job
