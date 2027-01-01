# SPLIT

An audio studio in the browser: split a song into its parts, edit it, mix it, and turn text into speech. Arabic and English.

**Live:** [musicsplit.app](https://musicsplit.app) (invite-only)

![The SPLIT home page](docs/images/home.png)

## What it does

- **Split into parts:** voice and music, or vocals, drums, bass and the rest, with mute, solo and save.
- **Edit:** trim, speed, pitch, fade, volume, noise cleaning, equaliser, echo and more, with a preview before applying.
- **Mix and merge:** play clips together with their own levels and timing, or join them one after another.
- **Voiceover:** turn a text into speech and keep it as a clip.
- **Accounts and administration:** invite codes, e-mail verification, Google sign-in, per-account limits and an audit log.

## How it fits together

```mermaid
flowchart LR
  B[Browser<br/>React] --> V[Vercel]
  V -- /api --> S[Spring Boot<br/>on Render]
  S --> DB[(PostgreSQL<br/>Neon)]
  S --> R2[(Private files<br/>Cloudflare R2)]
  S -- job --> W[Python worker<br/>Demucs on a Modal GPU]
  W -- short-lived links --> R2
  S --> G[Gemini<br/>voice]
  S --> M[Resend<br/>e-mail]
```

## Decisions worth a look

| Problem | Approach | Record |
| --- | --- | --- |
| Editing is too slow for a web request | A job queue in PostgreSQL with `FOR UPDATE SKIP LOCKED` and recovery of stuck jobs | [ADR-002](docs/adr/ADR-002-async-edit-jobs-postgres-queue.md) |
| Stolen sessions | Short access tokens, rotating refresh tokens stored as hashes, reuse revokes the whole family | [ADR-003](docs/adr/ADR-003-auth-tokens.md) |
| Two uploads must not pass the storage limit together | Space is reserved before the file is read | [ADR-009](docs/adr/ADR-009-quota-rule.md) |
| Separation needs a GPU the web server does not have | A separate worker that only receives temporary links, never credentials to the storage | [ADR-005](docs/adr/ADR-005-demucs-separate-worker.md) |

More in [docs/adr](docs/adr). What is still missing before a public launch is written down in
[docs/going-to-production](docs/going-to-production).

## Stack

Java 21, Spring Boot 4.2, Spring Security, PostgreSQL, Flyway, FFmpeg · React 19, TypeScript, Vite, TanStack Query ·
Python, Demucs, Modal · JUnit 5, Testcontainers, ArchUnit, Vitest · Docker, GitHub Actions

## Run it locally

You need Java 21, Node.js, Docker and FFmpeg.

1. Copy `.env.example` to `.env` and set your own values.
2. Start PostgreSQL, MinIO and Mailpit: `docker compose up -d`
3. Start the server: `./mvnw spring-boot:run -Dspring-boot.run.profiles=dev`
4. In `frontend/`: `npm install`, then `npm run dev`, and open `http://localhost:5173`

Splitting and voiceover need their own Modal and Gemini keys; without them those two features are off.

## Tests

```bash
./mvnw verify                  # server: unit, integration (Testcontainers) and architecture tests
cd frontend && npm run check   # lint, format, module boundaries, tests and build
cd worker && python -m unittest discover -s tests
```

## About

Built by [Amir Hany](https://github.com/AmirHany2001) as a learning project, with an AI coding agent as pair and teacher.
