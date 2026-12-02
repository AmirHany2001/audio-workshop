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
