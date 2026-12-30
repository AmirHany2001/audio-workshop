# Hosting and costs

No prices are written here on purpose: they change, and nothing below was checked on the day of writing. Before
deciding, open each provider's pricing page and put the real number in the "cost" column.

## Today (phase 1, free)

| Part | Service | Free-tier limits that hurt us | Seen or measured |
|---|---|---|---|
| API (Spring Boot + FFmpeg, Docker) | Render Free | Sleeps after about 15 minutes idle (cold start), 512 MB RAM, 0.1 CPU, ephemeral disk, no scheduled jobs while asleep | Container peak 287 of 512 MB with a 10 minute MP3; 10 minute MP3 generate 47.8 s, trim 16.7 s. Cold start and SMTP not measured. |
| Frontend | Vercel Hobby | Non-commercial use only, request body limit near 4.5 MB (uploads must go straight to the API) | Rewrite `/api` works, cookie passes through (ADR-003) |
| Database | Neon Free | About 0.5 GB, scales to zero (slow first query), limited compute hours | Not measured |
| File storage | Cloudflare R2 (planned, ADR-004) | Free allowance, card may be required (VERIFY) | Not set up yet |
| Mail | Brevo or Resend (planned, ADR-007) | Daily send limits, sender domain setup (VERIFY) | Not set up yet |

## What to buy first (suggested order)

The order follows "what hurts real users most per unit of money". Revisit with real usage numbers.

1. **A domain name.** Cheap, and it unlocks the same-site cookie setup, email sender authentication and a stable URL.
2. **An always-on API host** (paid Render instance, Fly.io, Railway, Hetzner or similar small VPS). Removes the sleep and
   the 0.1 CPU, which makes login (BCrypt) and FFmpeg jobs much faster. A VPS also allows a separate worker container.
3. **A managed PostgreSQL with backups** (paid Neon or the host's own). Removes the cold start and gives restore points.
4. **Object storage growth** when the free allowance fills (R2 charges for storage and operations, not for egress).
5. **A transactional email plan** when the free daily limit is too small.
6. **A bigger worker** only if source separation (Demucs, ADR-005) is turned on. It needs much more RAM and CPU than FFmpeg.
7. **Monitoring** (uptime and error tracking) usually has a free tier that is enough at first.

## Costs to estimate when the time comes

Fill this table with real numbers, with a date.

| Item | Provider chosen | Monthly cost | Date checked |
|---|---|---|---|
| Domain | `musicsplit.app`, bought at Cloudflare Registrar; auto-renew is OFF, expires 2027-12-20: renew by hand before that or the site goes down | yearly, price not checked | 2026-12-30 |
| API host (always on) | | | |
| Worker (if separate) | | | |
| PostgreSQL | | | |
| Object storage | | | |
| Email | Resend planned (free: 100/day, 3,000/month, needs a verified domain). Code is ready (S1-6); idle until configured. | 0 | 2026-12-10 |
| Monitoring | | | |
| Frontend (if Vercel Pro is needed) | | | |

## Voiceover (Gemini speech)

Free today, with 3 requests a minute and 10 a day for each of two models. Paid prices seen in Google's documentation in December 2026, per million tokens (text in / audio out): Flash TTS 1 / 18 USD from 2027, Flash Lite TTS 1 / 12 USD. Check them again before turning billing on.

## Moving is meant to be easy

The API is a Docker image and the same one runs in Docker Compose locally, so changing the host is mostly changing
environment variables (`DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `SPRING_PROFILES_ACTIVE=prod`, later the
storage and mail keys) and the CORS origins in `application.yml`. Things that need a conscious change when moving:

- `app.cors.allowed-origins` and the frontend domain.
- `app.refresh.cookie-secure` stays `true` in production. Cookie `Path` and `SameSite=Lax` assume frontend and API are
  the same site (today through the Vercel rewrite, later through a shared parent domain).
- Client IP: whatever proxy sits in front decides what `X-Forwarded-For` contains. Re-measure the rate limiter after
  every change of proxy (see known-limitations.md).
- Single instance assumptions: in-memory rate limit buckets, unknown-email lockout counters, and the OAuth session
  (R3 in backend-design). Two instances need a shared store first.
- Render ignores changes in `docs/**` and `frontend/**` (deploy filter); copy that idea to the new host's CI.
