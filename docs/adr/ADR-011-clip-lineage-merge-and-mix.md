# ADR-011: Reusing saved clips (lineage, MERGE and MIX)

**Status:** Accepted
**Date:** 2026-11-22
**Deciders:** mouri2001

## Context
Users want saved clips to stay usable: pick several from "my projects", join them one after another (merge), play them together with separate levels (mix), or edit them again. The brief had an open conflict: merge needs several sources, but the original upload is deleted after processing.

## Decision
- A saved clip is a finished MP3 plus a record of what was done. It is not an editable project: the original upload is gone, so "edit again" means editing the saved result (second generation).
- Every merge, mix or further edit produces a new, independent clip (new row, new file). Inputs are kept only as provenance in `clip_sources` (derived clip, source clip, position, gain). Deleting or expiring an input never breaks a derived clip.
- `MERGE` joins inputs one after another. `MIX` overlays inputs at the same time, each with its own gain from 0 to 200 percent; output length is the longest input, shorter ones padded with silence; a limiter prevents clipping. Both are operations in the ordered operation list.
- Limits: at most 10 input clips and 20 minutes total per job. A derived clip counts toward quota like any clip.
- Every input clip id must belong to the requester and be in state DONE; otherwise the request fails with 404. This is checked in one place.
- A clip that is an input of a queued or running job is skipped by the purge job.
- Using a clip as an input does not renew its 30-day life.
- Browser preview of a mix uses the Web Audio API with one gain control per track. The server renders the final file only when the user saves.

## Options Considered

### Option A: Derived clips with provenance only (chosen)
Complexity: medium. **Pros:** simple lifecycle, no dependency between clips, fits quota and retention rules. **Cons:** every re-edit is lossy.

### Option B: Editable projects (keep originals and a timeline)
**Pros:** non-destructive editing. **Cons:** stores full originals (much more storage and a larger copyright footprint), breaks the delete-original rule, and is a different product.

### Option C: Derived clips that depend on their inputs
**Cons:** deleting or expiring a clip would break others; complex rules.

## Trade-off Analysis
Quality of repeated edits is traded for a small, safe model. The deliberate gap is that users cannot reopen the original timeline.

## Consequences
- Easier: retention, quota, ownership checks.
- Harder: input validation for many ids, purge versus running jobs, the second-generation warning.
- Revisit: editable projects if the group really needs them, with a new storage and legal review.

## Action Items
1. [ ] `clip_sources` table with gain and position
2. [ ] Ownership and state check for every input id (test with another user's id)
3. [ ] Purge skips clips used by active jobs
4. [ ] Limiter and gain range tests (0 to 200 percent)

## Update 2026-11-28 (temporary stems in MIX, F9)
- A MIX input may be a saved clip or a temporary separation result (`job_outputs`). `clip_sources` gets a nullable `source_output_id` and a CHECK that exactly one of `source_clip_id` and `source_output_id` is set. This lets the user mix stems and save only the mix without spending quota slots on the stems. MIX takes N inputs, not two.
- Rules: the output must belong to a job of the requester and must not have expired; the 24-hour cleanup skips outputs that are inputs of a QUEUED or PROCESSING job. If a temporary output is deleted later, its provenance row is removed with it and the derived clip stays.
- Saved stems are independent clips; each has a `clip_sources` row pointing at the source clip.
- No "quick mix" screen (author decision). To mix two uploaded files the user uploads both (each becomes a saved clip), mixes them from "my projects", saves the mix, and may delete the inputs.
- Preview of a mix in the browser (Web Audio API) takes at most 3 simultaneous tracks, because each decoded stem needs about 100 MB of browser memory.

## Update 2026-12-21 (author decisions while building MERGE)
- **Editing ONE clip keeps replacing it** (Trim, Fade and the rest on a finished clip give a new result in the same clip, as built in Stage 1). The author decided this on purpose: the original upload must not be kept (copyright footprint, ADR-015), so a result that replaces the clip is the honest model. The line above that said "every further edit produces a new clip" is changed: only **MERGE and MIX** produce a new, independent clip.
- **MERGE has a crossfade** (an overlap where one clip fades out while the next fades in). Default 2 seconds, 0 to 5 seconds, 0 means a plain join. Every clip must be at least twice as long as the crossfade. Result length = sum of the lengths minus one crossfade per join. One FFmpeg encode makes it, so it costs one generation of quality.
- Inputs: 2 to 10 clips, the same clip may appear twice, 20 minutes at most for the result. A clip that is not the caller's, or does not exist, is a 404; the caller's own clip that is not finished is a 409 (`CLIP_NOT_READY`), because telling an owner about their own clip reveals nothing.
- While a merge is queued or running, its inputs cannot be deleted or edited again (409 `CLIP_BUSY`). The merge also bumps the version of every input, so a change at the very same moment fails instead of pulling the file away.
- A merge inserts the new clip as QUEUED with room reserved (clip count and bytes, under the same user lock as an upload); an input is never deleted by the merge job.
- `clip_sources` exists (V11) with `gain` for MIX; `source_output_id` (temporary stems) comes with the separation stage.
- **MIX built (2026-12-21, V12 adds `start_offset_ms`).** Inputs play together, each with `gain` 0 to 2.00 and a start time; the result lasts until the latest end; amix runs with `normalize=0` (100% means 100%, no hidden division by the input count) and a limiter at 0.95 prevents clipping. Mute and solo are screen features (gain 0), not server features.
- **Ready-made sounds built (2026-12-21, V13).** `sound_effects` holds the library; `clip_sources` has `source_sound_id` and a CHECK that exactly one of `source_clip_id` and `source_sound_id` is set. A mix may use a sound as an input but needs at least one of the user's own clips. The library ships inside the jar and `SoundLibrarySync` brings it into the database and storage at start-up (instead of an admin command), so nothing has to be run by hand on production. Sounds are for every signed-in user (no owner), are never deleted (only hidden), and are not counted in the quota.
