# ADR-009: Per-user quota rule

**Status:** Accepted
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
The first idea was 10 clips and 30 to 50 MB per user. That implies about 3 to 5 MB per clip, but a 10-minute mp3 is roughly 10 to 24 MB and mp4 clips are larger. Upload limits (50 to 100 MB) and "about 10 minutes" were also inconsistent. In-flight uploads and failed jobs also need a defined treatment.

## Decision (proposed numbers, author to confirm)
- Two limits: at most 10 saved clips per user, and at most 100 MB total stored per user.
- Upload limit per source file: 100 MB and 10 minutes. The original is temporary and does not count after it is deleted.
- Output limit per clip: 25 MB.
- A clip row reserves quota when upload starts (same transaction as the check). Failed and abandoned reservations are released by a sweep.
- The UI always shows "X of Y used".
- All numbers live in one configuration table that code reads, so they can change without a release. Entitlements for a future paid tier read from the same place through an `EntitlementService`.

## Options Considered

### Option A: Count and bytes (chosen)
**Pros:** simple to explain, protects both rows and storage. **Cons:** two checks.

### Option B: Count only
**Cons:** one huge clip can use the whole bucket.

### Option C: Bytes only
**Cons:** many tiny clips still cost rows and cleanup work.

## Trade-off Analysis
Two limits are a little more code but remove the contradiction and make abuse harder. Storage is cheap at five users (500 MB at most, VERIFY against free storage limits).

## Consequences
- Easier: predictable storage use, a clear upgrade path for tiers.
- Harder: reservation logic and the reaper for abandoned uploads.
- Revisit: numbers after real files from the group are measured.

## Action Items
1. [x] Author confirmed the numbers
2. [x] Put the limits in the configuration table (`app_settings`, read by `LimitsService`, cached 15 s; S1-12)
3. [x] Test quota reservation under concurrent uploads (S1-12: 8 threads, room for 3, 20 repetitions)

## Update 2026-11-22 (after ADR-010 to ADR-012)
- The standard MP3 is about 1.44 MB per minute, so 100 MB per user is about 69 minutes of saved audio in total.
- `max_output_bytes` is raised from 25 MB to 30 MB so a 20-minute merge (about 28.8 MB) fits.
- Derived clips (merge, mix, edit again) count as normal clips. Temporary separation results do not count until saved.
- Open point: a 10-minute 16-bit WAV upload is about 106 MB, above the 100 MB upload limit. Options: keep the limit and ask users to upload MP3, or raise it to 150 MB. Author to decide.
- Decided (author, 2026-11-22): the upload limit is raised to 150 MB (`max_upload_bytes=157286400`), so a 10-minute WAV fits. The upload must be streamed to disk, never held in memory (free hosts have about 512 MB RAM), and the limit is configurable in `app_settings`, so it can be lowered if the Stage 0 spike shows the host cannot cope.
- Update 2026-11-28 (F8): per-account limits. `users.max_clips_override` and `users.max_bytes_override` replace the defaults in `app_settings` when set; the admin changes them without a release. The quota check reads the override first. The shared friends account is expected to get larger limits.
