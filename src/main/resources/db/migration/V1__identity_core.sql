-- V1: identity core. Source of truth: docs/schema-design.md (section 3).
-- Conventions: BIGINT identity keys, TIMESTAMPTZ in UTC, short vocabularies are VARCHAR + CHECK.

CREATE TABLE invite_codes (
  id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code_hash    CHAR(64)    NOT NULL UNIQUE,          -- SHA-256 of the code, never the code itself
  max_uses     INT         NOT NULL DEFAULT 1 CHECK (max_uses > 0),
  used_count   INT         NOT NULL DEFAULT 0 CHECK (used_count >= 0),
  expires_at   TIMESTAMPTZ,
  revoked_at   TIMESTAMPTZ,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (used_count <= max_uses)
);

CREATE TABLE users (
  id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  email              VARCHAR(254) NOT NULL,
  password_hash      VARCHAR(100),                   -- BCrypt; NULL for Google-only accounts
  google_sub         VARCHAR(255) UNIQUE,            -- the stable Google user id, never the email
  role               VARCHAR(10)  NOT NULL DEFAULT 'USER'   CHECK (role IN ('USER','ADMIN')),
  status             VARCHAR(12)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','SUSPENDED')),
  email_verified_at  TIMESTAMPTZ,
  failed_login_count INT          NOT NULL DEFAULT 0 CHECK (failed_login_count >= 0),
  locked_until       TIMESTAMPTZ,
  invite_code_id     BIGINT REFERENCES invite_codes(id) ON DELETE SET NULL,
  preferred_language VARCHAR(2)   NOT NULL DEFAULT 'en' CHECK (preferred_language IN ('ar','en')),
  max_clips_override INT          CHECK (max_clips_override > 0),   -- NULL = use app_settings
  max_bytes_override BIGINT       CHECK (max_bytes_override > 0),
  created_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  updated_at         TIMESTAMPTZ  NOT NULL DEFAULT now(),
  -- Every account must have some way to sign in.
  CONSTRAINT ck_users_has_credential CHECK (password_hash IS NOT NULL OR google_sub IS NOT NULL)
);
CREATE UNIQUE INDEX uq_users_email_lower ON users (lower(email));  -- "A@x.com" = "a@x.com"
CREATE INDEX ix_users_invite_code ON users (invite_code_id);       -- FK index

CREATE TABLE user_consents (
  id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  document    VARCHAR(20) NOT NULL CHECK (document IN ('TERMS','PRIVACY')),
  version     VARCHAR(20) NOT NULL,
  accepted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (user_id, document, version)                -- also serves as the FK index on user_id
);

CREATE TABLE app_settings (
  key         VARCHAR(60) PRIMARY KEY,
  value       VARCHAR(200) NOT NULL,
  description VARCHAR(300),
  updated_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Stage 1 seed values. Later stages add their own keys in later migrations.
INSERT INTO app_settings (key, value, description) VALUES
  ('max_clips_per_user',   '10',          'Saved clips per account'),
  ('max_bytes_per_user',   '104857600',   'Storage per account in bytes (100 MB)'),
  ('max_upload_bytes',     '157286400',   'Largest upload in bytes (150 MB)'),
  ('max_upload_seconds',   '600',         'Longest upload in seconds'),
  ('max_output_bytes',     '31457280',    'Largest result file in bytes (30 MB)'),
  ('retention_days',       '30',          'Days a saved clip is kept'),
  ('reminder_first_days',  '7',           'First deletion reminder, days before'),
  ('reminder_second_days', '2',           'Second deletion reminder, days before'),
  ('registration_mode',    'INVITE_ONLY', 'INVITE_ONLY or CLOSED');
