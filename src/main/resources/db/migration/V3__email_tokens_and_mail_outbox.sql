-- V3: single-use e-mail tokens and the mail outbox. Source of truth: docs/schema-design.md (email_tokens), plus the outbox.

-- A link in an e-mail (verify the address now, reset the password in S1-7). Like refresh tokens, only the SHA-256
-- of the random token is stored. used_at makes it single-use.
CREATE TABLE email_tokens (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  purpose     VARCHAR(20) NOT NULL CHECK (purpose IN ('VERIFY_EMAIL','RESET_PASSWORD')),
  token_hash  VARCHAR(64) NOT NULL UNIQUE CHECK (char_length(token_hash) = 64),
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ix_email_tokens_user ON email_tokens (user_id);

-- Transactional outbox: "this e-mail must be sent". The row is written in the same transaction as the business change
-- (a new account), and a dispatcher sends it later and marks it SENT. A crash cannot lose it.
-- The row holds no secret and no text: the token is created and the text is built when the mail is sent.
CREATE TABLE mail_outbox (
  id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id          BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  type             VARCHAR(30)  NOT NULL CHECK (type IN ('VERIFY_EMAIL','ACCOUNT_EXISTS_NOTICE','RESET_PASSWORD')),
  status           VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SENT','FAILED')),
  attempts         INT          NOT NULL DEFAULT 0 CHECK (attempts >= 0),
  next_attempt_at  TIMESTAMPTZ  NOT NULL DEFAULT now(),   -- also the lease: pushed ahead while a worker is sending
  last_error       VARCHAR(200),                          -- a short reason, never a token or an address
  created_at       TIMESTAMPTZ  NOT NULL DEFAULT now(),
  sent_at          TIMESTAMPTZ
);
CREATE INDEX ix_mail_outbox_user ON mail_outbox (user_id, type, created_at);                  -- cooldown check, FK index
CREATE INDEX ix_mail_outbox_due ON mail_outbox (next_attempt_at) WHERE status = 'PENDING';    -- the dispatcher's query
