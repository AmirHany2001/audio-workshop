# ADR-003: Authentication tokens and the cross-site setup

**Status:** Proposed
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
The author wants to learn JWT and OAuth2. The frontend is on Vercel and the API on another host, so they are different sites. Cookies from the API are then third-party cookies, which browsers increasingly block or restrict through SameSite rules. A stateless JWT cannot be revoked before it expires.

## Decision
- Short-lived access JWT (about 15 minutes), kept in memory in the SPA and sent in the `Authorization` header.
- Random refresh token, stored hashed in the database, rotated on every use, revoked on logout and on password change.
- The refresh token travels in an `HttpOnly`, `Secure` cookie. To keep that cookie first-party, small `/api` JSON calls go through a Vercel rewrite so the browser sees the same origin. File uploads go directly to the API with the access token in a header (Vercel body limit about 4.5 MB, VERIFY).
- Google OAuth2 login is a later stage. Link accounts only by verified email.
- Fallback if the cookie plan fails in testing: server-side session cookie behind the same rewrite.

## Options Considered

### Option A: Access JWT + rotating refresh token (chosen)
| Dimension | Assessment |
|---|---|
| Complexity | High |
| Security | Good if rotation and hashing are done |
| Learning value | High (JWT, filters, revocation) |
| Risk | Cross-site cookie behavior |

### Option B: Server-side session cookie
| Dimension | Assessment |
|---|---|
| Complexity | Low |
| Security | Simple, easy revocation, needs CSRF protection |
| Learning value | Medium |

### Option C: Access token only, no refresh
**Cons:** either long-lived tokens (unsafe) or frequent re-login.

## Trade-off Analysis
Option B is simpler and avoids most cookie issues; Option A is what the author wants to understand and what interviews ask about. The rewrite keeps A viable. If it burns more than a few hours in Stage 0, switch to B.

## Consequences
- Easier: explaining and demonstrating JWT, refresh rotation and revocation.
- Harder: CORS or rewrite setup, token storage decisions, CSRF reasoning for the cookie.
- Revisit: Google OAuth2 flow shape for an SPA (custom success handler or ID-token verification).

## Action Items
1. [ ] Prototype login plus refresh across Vercel and the API host in Stage 0
2. [ ] Set `server.forward-headers-strategy` for correct client IPs behind the proxy
3. [ ] Login and register rate limiting

## Update 2026-11-28: Google sign-in moves into the first auth stage (F5)
- Decided (author): Google sign-in is part of the first auth stage, next to email and password, and the build follows option A: Spring Security `oauth2Login` with the Authorization Code flow on the backend. After the callback our backend issues our own access JWT and rotating refresh token. Tokens are never put in a redirect URL: the browser gets the refresh cookie (or a one-time code the SPA exchanges for tokens) before being sent back to the frontend. The redirect URI must work through the same-origin Vercel rewrite (VERIFY in the Stage 0 cookie test).
- Google returns the email and an `email_verified` claim. `email_verified_at` is set only when the claim is true.
- Identity lookup: first by `users.google_sub` (Google's stable id, never the email), then by email only under the linking rule: link a Google identity to an existing password account only when that account's email is already verified. If an unverified password account with the same email exists, it is not linked; its credentials are removed and a new account is created. This blocks account pre-hijacking.
- Invite-only still applies: a first-time Google user without an account must give a valid invite code before the account is created. Returning users do not.
- The Google client id and secret live in environment variables, never in git. Consent screen setup and publishing status are VERIFY. The author creates the Google Cloud project; the app only reads the two values.
- Effort: the auth stage grows by about 15 to 25 hours. The JWT and refresh decision above stays Proposed until the Stage 0 cookie test.
