# ADR-012: Temporary job results and choose-to-save (vocal separation)

**Status:** Accepted as a design (worker host pending, ADR-005)
**Date:** 2026-11-22
**Deciders:** mouri2001

## Context
Vocal separation produces two files, vocals and instrumental. The user wants to preview both and save the music, the vocals, or both. Saving everything automatically would waste quota and storage; asking the user before the work is done is not possible.

## Decision
- A `SEPARATE` job does not create clips. It creates up to two rows in `job_outputs` (kind VOCALS or INSTRUMENTAL), each a standard MP3 in object storage, with `expires_at` = now plus 24 hours (`unsaved_result_ttl_hours`).
- Temporary results are private to the owner, do not appear in "my projects" and do not count toward quota.
- Saving a result creates a normal clip (state DONE, 30-day expiry, quota counted, lineage to the input clip) that takes over the same storage object, and links `job_outputs.saved_clip_id` to it. Saving both creates two clips and needs two free slots. With one free slot the user can save one and sees a clear message.
- When the job is queued, check that at least one slot is free and warn if fewer than two, so the user does not wait and then fail.
- A cleanup job deletes outputs where `saved_clip_id IS NULL AND expires_at <= now()`, object first, then the row. It uses catch-up queries like the other scheduled jobs.
- The sliders for vocals and music on the result screen use the `MIX` operation (ADR-011): "save mix" creates a third kind of result, a normal clip.
- Preview streams through the authenticated API and supports HTTP Range requests.
- Separation length cap: 5 minutes (VERIFY on the chosen worker host). Longer inputs are rejected with a clear message.

## Options Considered

### Option A: Temporary outputs with a TTL (chosen)
**Pros:** user control, no wasted quota, simple rule. **Cons:** a new table and a cleanup job.

### Option B: Save both stems as clips automatically
**Pros:** simplest. **Cons:** uses two quota slots every time, forces the user to delete what they did not want.

### Option C: Keep results only in the browser
**Cons:** large downloads of both files on every job, and results are lost if the page closes.

## Trade-off Analysis
One more table and sweep buys a good user flow and keeps quota honest.

## Consequences
- Easier: users choose; quota stays predictable.
- Harder: object ownership moves from a temporary output to a clip (no copy: reuse the key), races between save and cleanup (save locks the output row and checks it has not expired).
- Revisit: the 24-hour window and the 5-minute cap after real use.

## Action Items
1. [ ] `job_outputs` table and cleanup job
2. [ ] Save endpoint with quota check and row lock
3. [ ] Range support on the audio stream endpoint
4. [ ] Verify the Demucs worker host before building (ADR-005)

## Update 2026-11-28 (instrument separation F9, cleanup preview F6)
- `job_outputs.kind` is widened: `VOCALS`, `INSTRUMENTAL` (Mode A), `DRUMS`, `BASS`, `GUITAR`, `PIANO`, `OTHER` (Mode B) and `PREVIEW` (cleanup preview, TTL about 1 hour, no quota). All names fit `VARCHAR(12)`; keep VARCHAR plus CHECK.
- `edit_jobs.params` (JSONB) stores the mode and the pinned model id; a SEPARATE job has `runner = WORKER`.
- Saving is "save selected" in one transaction, all or nothing: lock the user row, lock the chosen outputs in id order, check slots and bytes for all of them, create all clips or none. With too few slots it returns the free count and the number chosen and saves nothing. A refusal never deletes anything: unsaved results keep their full 24 hours, so the user can delete a clip to free a slot and come back. The UI shows the hours left.
- Cap on unsaved results: 10 per account (`max_unsaved_results`, overridable per account, F8). The submit checks it.
- Upload all stems under one job prefix and mark the job DONE only after every stem is uploaded and every row inserted in one transaction. A retry deletes the earlier attempt's objects first. A request for an expired stem answers "expired".
- Preview in the browser: one stem at a time (streamed, Range supported), plus a browser-side mix preview of at most 3 tracks (ADR-011).
- Status: accepted as a design; the worker host stays open (ADR-005).
