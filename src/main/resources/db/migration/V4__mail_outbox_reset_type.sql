-- V4: the outbox can also queue password-reset mails (S1-6 created it with two types).
-- V3 is already applied on Neon and is never edited, so the CHECK is replaced here.
ALTER TABLE mail_outbox DROP CONSTRAINT mail_outbox_type_check;
ALTER TABLE mail_outbox ADD CONSTRAINT mail_outbox_type_check
  CHECK (type IN ('VERIFY_EMAIL','ACCOUNT_EXISTS_NOTICE','RESET_PASSWORD'));
