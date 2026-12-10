# Known limitations (accepted for the private phase)

Each entry: what is weak, why we accepted it, what makes it matter, and where it lives. Add a line whenever a task
takes a shortcut on purpose.

## Security and abuse

| # | Limitation | Why accepted | Matters when | Where |
|---|---|---|---|---|
| L1 | The per-address rate limit can be bypassed by calling the API host directly with a forged `X-Forwarded-For`. Measured on Render on 2026-12-10: Render does not overwrite it. Spring `framework` mode takes the leftmost entry. | A global bucket (120 per minute per endpoint, all callers together) and per-account lockout still hold. Few users, invite only. | Open sign-up, or anyone targeting the API | `RateLimitFilter`, `RateLimiter`, backstop test `RateLimitBackstopIntegrationTest`, backend-design E6/R6, ADR-003 check 6 |
| L2 | The global bucket can be used up by a flood, which slows real logins for a minute. | Better than unlimited BCrypt checks on a 0.1 CPU host. | Real users who log in often | `app.rate-limit.global-auth-per-minute` |
| L3 | Rate limit buckets and the lockout counters of unknown emails live in memory: lost on restart, not shared between instances. A restart resets them. | One instance, restarts are rare. | More than one instance, or targeted attackers who can cause restarts | `RateLimiter`, `LoginAttempts` |
| L4 | A real account keeps its failed count until a correct login (no decay); an unknown email forgets after a day. A very slow attacker could tell the difference. | Needs many hours per guess and gives one bit. | High-value targets | `LoginAttempts`, `UserRepository.recordLoginFailure` |
| L5 | Lockout can be used to annoy a user (lock their account on purpose every 15 minutes). | Short lock, auto unlock, per-address limit. | Open sign-up, hostile users | `app.lockout.*` |
| L6 | A tiny timing difference remains between a real account and an unknown email (one extra UPDATE of about a millisecond). | Below network noise. | A precise attacker very close to the server | `LoginService` |
| L7 | HS256 JWT with one shared secret and no key id. Rotation logs everyone out. | Simple and fine for one service. | Several services verify tokens, or planned rotations | `JwtConfig`, `AppProperties.Jwt` |
| L8 | Email is not verified yet on login and there is no password reset or mail at all (S1-6, S1-7 not built). Registration is invite only. | Not needed for friends. | Before any open sign-up | backend-design E5 |
| L9 | No admin or invite endpoint in production yet (S1-8), so the only way to create users is the database. | Planned task. | Before friends can join | backend-design S1-8 |

## Hosting and data

| # | Limitation | Why accepted | Matters when | Where |
|---|---|---|---|---|
| L10 | Render Free sleeps; the first request after idle waits for a cold start (not measured), and `@Scheduled` jobs do not run while asleep. | Free. Retention logic uses catch-up queries (ADR-007/008). | Anyone waiting for the first page | ADR-007 |
| L11 | BCrypt strength 10 was chosen without measuring on Render (0.1 CPU). | Measure later. | Slow logins, or a need to raise the cost | `app.security.bcrypt-strength` |
| L12 | Neon Free cold start and a small size limit. | Free. | First request after idle, many clips | backend-design R4 |
| L13 | Ephemeral disk on the API host; uploads exist twice during processing. | Files go to object storage; jobs clean up. | Large files, small disk | backend-design R10 |
| L14 | Only Chromium was tested for the cookie flow. Firefox and Safari are not tested. | The author has no other browser at hand yet. | Friends using Safari on iPhone | ADR-003 check 4 |
| L15 | CORS and cookie settings are tied to the Vercel URL and the Vercel rewrite. | Works today. | A custom domain or another frontend host | `app.cors.allowed-origins`, ADR-003 |
| L16 | Done in S1-6: `HousekeepingJob` deletes old refresh tokens, e-mail tokens and finished outbox rows every 6 h. | | | |
| L17 | Refresh token reuse detection is only logged (WARN), nobody is alerted. | One user group. | Real users and real attackers | `RefreshTokenService` |

| L21 | Outbox delivery is at-least-once: a crash after the provider accepted a mail but before `SENT` is saved sends it twice. | A duplicate verification mail is harmless. | Mails that must never repeat (payments) | `AccountMailDispatcher`, Resend idempotency key |
| L22 | FAILED mails (5 failed attempts or a permanent rejection) are only logged, nobody is alerted and the user must press "resend". | Few users. | Real users | `OutboxStore` |
| L23 | The per-account mail cooldown has a tiny race: two requests at the same instant can both pass and send two mails. | One extra mail is harmless. | Abuse at scale | `AccountMailQueue.enqueueUnlessRecent` |
| L24 | Mail provider is not configured in production until the domain exists, so nobody can verify an address there. | Waiting for the domain purchase. | Friends want to register | checklist section 3 |

| L25 | The whole Google flow (S1-9 and S1-10) was tested with Spring's OIDC objects and the real handler, never against the real Google, and without the frontend pages (`/auth/callback` with its invite step). | No Google client and no frontend yet. | Anyone tries "Sign in with Google" | `GoogleLoginSuccessHandler`, manual-test-plan section C |
| L27 | Linking Google to a verified account sends the owner no notice, and there is no way to unlink Google or to see which sign-in methods an account has. | Small trial group. | Real users | `GoogleLoginSuccessHandler` rule 3 |
| L26 | The OAuth state lives in an HttpSession in memory (Tomcat). More than one instance, or a restart in the middle of a login, breaks that login attempt. | One instance; a login takes seconds. | A second API instance | `GoogleOAuthConfig` |

## Process

| # | Limitation | Why accepted | Matters when |
|---|---|---|---|
| L18 | No CI: tests run only on the author's machine. | Early stage. | More than one contributor |
| L19 | No staging environment: every push to `main` deploys to the real service. | Friends only. | Real users |
| L20 | No written deploy checklist or `CLAUDE.md` yet. | Pending from the original plan. | Any new session or contributor |
