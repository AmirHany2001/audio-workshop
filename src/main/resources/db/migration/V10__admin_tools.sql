-- S1-30: the admin tools. Timed suspension, ban by e-mail (kept apart from the user row so it survives deleting the
-- account), an audit log of admin actions, and a note on invite codes.

-- A banned account keeps its row (status BANNED) until the admin deletes it; the e-mail is also in banned_emails.
ALTER TABLE users DROP CONSTRAINT users_status_check;
ALTER TABLE users ADD CONSTRAINT users_status_check CHECK (status IN ('ACTIVE','SUSPENDED','DELETING','BANNED'));
-- NULL while SUSPENDED means "until the admin lifts it"; a date means it lifts itself then.
ALTER TABLE users ADD COLUMN suspended_until TIMESTAMPTZ;

CREATE TABLE banned_emails (
  id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  email      VARCHAR(254) NOT NULL,
  reason     VARCHAR(500),
  banned_by  BIGINT REFERENCES users(id) ON DELETE SET NULL,
  created_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX uq_banned_emails_lower ON banned_emails (lower(email));   -- "A@x.com" = "a@x.com"

-- Who did what to whom. No FK on the target: the row must outlive a deleted account. Never holds passwords or tokens.
CREATE TABLE admin_audit_log (
  id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  admin_id        BIGINT REFERENCES users(id) ON DELETE SET NULL,
  action          VARCHAR(30)  NOT NULL,
  target_user_id  BIGINT,
  target_email    VARCHAR(254),
  reason          VARCHAR(500),
  created_at      TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX ix_admin_audit_created ON admin_audit_log (created_at DESC);
CREATE INDEX ix_admin_audit_admin ON admin_audit_log (admin_id);   -- FK index

ALTER TABLE invite_codes ADD COLUMN note VARCHAR(100);   -- "for Ahmed": so the list says who a code was meant for
