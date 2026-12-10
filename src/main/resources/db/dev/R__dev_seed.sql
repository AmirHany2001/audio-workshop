-- Development data. Loaded ONLY with the dev profile (application-dev.yml adds classpath:db/dev to Flyway).
-- It is never on the production path: application-prod.yml does not list this folder.
-- Idempotent: running it again changes nothing that already exists.
CREATE EXTENSION IF NOT EXISTS pgcrypto;

-- Admin:  admin@example.test  /  dev-admin-password   (verified, role ADMIN)
INSERT INTO users (email, password_hash, role, email_verified_at)
VALUES ('admin@example.test', crypt('dev-admin-password', gen_salt('bf', 10)), 'ADMIN', now())
ON CONFLICT DO NOTHING;

-- A known invite code for local registration:  DEVX-0000-0000  (1000 uses, no expiry)
INSERT INTO invite_codes (code_hash, max_uses)
VALUES (encode(digest('DEVX00000000', 'sha256'), 'hex'), 1000)
ON CONFLICT (code_hash) DO NOTHING;
