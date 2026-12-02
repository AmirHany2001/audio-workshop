# F6: Audio Cleanup (noise, echo, wind and hum)

**Author:** mouri2001
**Date:** 2026-11-28
**Status:** Concept brief (brainstorm output). Nothing is built. Every external fact marked VERIFY is unchecked.

Related docs: `system-design.md` (section 3 job flow, section 8 Stage 2 row "noise reduction, echo/reverb", section 12 open questions), `adr/ADR-002` (async jobs), `adr/ADR-005` (Demucs worker), `adr/ADR-010` (MP3 as single format, one FFmpeg pass), `adr/ADR-011` (clip lineage), `adr/ADR-012` (temporary results, choose to save), `schema-design.md`, `feature-requests.md`.

## Overview

F6 adds three separate items to the Edit dropdown. They are never merged into one button.

1. Reduce background noise and background voices.
2. Reduce echo and room reverb.
3. Reduce wind and steady hum (for example a fan).

Target recording: speech with the microphone close to the mouth, so the voice is clearly louder than 5 to 6 people talking behind it. A fan or light wind may be present. The room has a mild echo (an empty hall with a table).

Goal in one sentence: remove as much unwanted sound as the technology allows while the voice still sounds natural (not thin, watery or metallic). The ops are named "reduce", because "remove" would promise more than the technology gives. "Maximum" describes the effort target, not a guaranteed result. If removal and natural voice conflict, natural voice wins.

Terms used here: an "op" is one typed edit in the clip's ordered op list (the JSONB `ops` on an edit job). The "spike" is a short test of candidate tools on a real recording before any integration work. "VERIFY" marks a fact that must be checked before it is relied on.

## Analysis

### What is technically achievable (reviewer consensus, to be confirmed by the spike)

| Problem | Realistic outcome | Main tools | Where it can run |
| --- | --- | --- | --- |
| Steady fan noise, rumble, mains hum | Good. This is the easiest case. | FFmpeg `highpass`, `afftdn`, a notch filter (`equalizer`/`bandreject`) | Inside Spring, in the existing FFmpeg pass |
| Wind | Low-frequency thump is reduced by `highpass`. Wind above about 200 Hz is not helped. Clipped wind cannot be recovered. | `highpass`, `afftdn` | Inside Spring |
| Non-speech background noise | Good to fair | RNNoise via FFmpeg `arnndn` (needs a separate `.rnnn` model file; VERIFY the FFmpeg build includes `arnndn`) | Inside Spring (small RAM) |
| Background voices (5 to 6 people) | Partial and unpredictable. RNNoise and DeepFilterNet treat speech as signal to keep, so distant speech is only partly reduced. Stronger settings thin the main voice. Close-mic level difference can be used by an expander or gate, which only helps between phrases. | DeepFilterNet (candidate), expander/gate | Gate in Spring. DeepFilterNet on a worker (VERIFY) |
| Echo and reverb | Weakest of the three. FFmpeg has no real dereverb filter. `afftdn` is a denoiser, not a dereverb. Possible candidates are a WPE-type method (VERIFY) or a generative enhancer. | Unproven | Unknown |

Resemble Enhance is a generative enhancer. It can change voice character, needs PyTorch, and is slow on CPU. It is the most likely candidate to fail "natural voice" on a free host. noisereduce is simple to install but assumes stationary noise, so it only helps with the fan. DeepFilterNet needs a Rust/PyTorch install, and its maintenance status and aarch64 wheel availability are VERIFY.

### Constraints inherited from the existing design

- The host for the Spring app has about 512 MB RAM, sleeps when idle and has an ephemeral disk (VERIFY). No PyTorch in the Spring image.
- ADR-010 and system-design section 3 say all chosen ops run in one FFmpeg pass, so the result is encoded once to MP3. AI models other than `arnndn` are not FFmpeg filters. They run in a separate process, usually on WAV.
- The uploaded file is already a 192 kbps MP3, so cleanup works on first-generation lossy audio. Re-editing a saved clip adds another generation (ADR-011 second-generation warning applies).
- ADR-005 (Demucs worker) is only Proposed. Its host is unverified and the worker is planned after Stages 0 to 3. It claims `SEPARATE` jobs only, and `edit_jobs.type` is currently restricted to `EDIT` and `SEPARATE`. The schema is design-only, so changes can go into the first migration.
- ADR-005 says WAV is never stored. Temporary intermediates need a carve-out.
- ADR-012 already defines temporary job outputs (24 h, Range streaming, choose to save). Its `kind` is currently VOCALS or INSTRUMENTAL.

### Composition: how the ops fit one pass

Three-step job when an AI stage is present:

1. FFmpeg decodes to an intermediate WAV (float or 16-bit, at the internal rate chosen in the spike; RNNoise and DeepFilterNet work at 48 kHz) and applies trim.
2. The AI stage reads and writes WAV.
3. The final FFmpeg step applies the remaining ops and encodes MP3 once.

Rules:
- Intermediates are never MP3 and never uploaded. Generation loss stays at one new lossy encode.
- Proposed fixed order: trim, cleanup, EQ, speed, fade, then volume, normalize, limiter. Normalizing before denoising boosts the noise. Cleanup sub-order (wind/hum first, then noise, then dereverb) is a starting guess. Test both orders for dereverb in the spike, since many models expect dry input.
- The server validates the order and rejects out-of-order requests, or sorts them itself.
- Intermediate size is about 10 MB per minute for 44.1 kHz 16-bit stereo, about double for float. A cap on cleanup length is needed (VERIFY against the host disk).
- Mono/stereo policy and resampling in and out are decided per model in the spike.
- For MERGE (ADR-011), cleanup should apply per input clip, before merging, because background noise differs between clips.
- Cleanup on cleanup stacks artifacts. The UI shows a warning when a clip already came from a cleanup op.

### Preview before saving

Producing a full-length preview costs as much as the real job. On a sleeping or slow host that can take minutes, and each strength change re-runs it. Design points:
- Preview a 15 to 20 s segment, with a start point chosen by the user. Segment previews can mislead for tools that estimate noise from the audio (`afftdn`, noisereduce), so the segment should contain noise-only passages. The UI says so.
- Preview uses the same op JSON and the same code path as the real job. Otherwise preview and result differ.
- Reuse the ADR-012 temporary output mechanism with a new `PREVIEW` kind and a short TTL (about 1 h), no quota use. ADR-012 needs a small update. Do not build a second temp-result system.
- Preview jobs must not take the one-active-job-per-clip slot, and are limited per user (one in flight).
- Original versus processed is played as a toggle at the same playback position.
- Fallback for the first slice: apply the op to the full clip, listen, delete if rejected. This costs quota (10 clips).

### Job and API changes (if all stages are built)

- Op types in the ordered list, for example `DENOISE`, `DEREVERB`, `DEWIND`. Names must not contain model names. Strength is an enum stored with the resolved parameters and an ops-version, never free text, so a model swap does not break old records.
- Schema: widen the `edit_jobs.type` check and shape check (for example a worker-routed type and `PREVIEW`), scope the unique indexes by type, add `PREVIEW` to `job_outputs.kind`, add `app_settings` keys (`max_cleanup_seconds`, preview TTL, a feature flag per AI op). Fold into the first migration.
- Endpoints: `POST /clips/{id}/edits` accepts the new types. New `POST /clips/{id}/previews` with `{ops, startMs, durationMs}` and `GET /previews/{id}/stream` with Range support.
- Worker: reuse the ADR-005 pull contract (authenticated claim, read from storage, write to storage, report). One generic contract for all worker job types, one engine interface behind it, concurrency 1, a hard timeout that kills the process tree, a heartbeat, and a user-visible "worker offline" status. Heavy jobs get no automatic retry (ADR-002 re-queues stuck jobs; a timed-out AI job should fail with a clear message).
- Old API code that receives an unknown op type returns a validation error, not a failed job.
- Log per job: duration, real-time factor, peak memory, model version.

### Risks

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Babble removal and natural voice conflict | The main goal may only be partly met | Written pass bar, labelled "experimental" if below it |
| Worker host unresolved, shared with Demucs | AI ops cannot ship, long jobs time out, a 5-minute Demucs job blocks cleanup | Do not start worker work for F6 before ADR-005 host is verified. Measure on the candidate host, not only the author's laptop |
| Python/ML install fragility (PyTorch images 2 to 6 GB, pinned old versions) | Build failures, big images | Max two spike candidates, pin versions and checksums, drop any model not installable reproducibly in about 2 h, Python only in the worker image |
| Licences (code and weights are separate) | A model may be unusable | Check before integration, record in a third-party file. Fallback is FFmpeg-only filters |
| Added effort | Crowds out other stages | Staging below |
| Real recordings contain real people | Privacy | Keep the sample out of the repo unless the group agrees |

## Goals vs. Non-Goals

### Goals

- Three separate Edit-dropdown items with exact labels: "Reduce background noise", "Reduce echo", "Reduce wind and hum" (labels to be confirmed).
- Strongest cleanup that still sounds natural on the target recording type. The spike sample is the only acceptance bar. No claim is made for other recordings.
- Original versus processed listening before saving.
- Output is always the standard MP3. Video is not kept.
- Free open-source tools only, licences checked.

### Definition of done (proposed, author to confirm the numbers)

- Sample set frozen in a `samples/` folder with a README: the author's 30 s recording, a babble-plus-fan clip, a wind clip, a hall-echo clip, a clean-speech clip (checks for damage), and a music or laughter clip (false-positive check). Add 2 to 3 synthetic mixes (clean speech plus noise, babble and reverb at known levels) so results can be measured.
- A script runs each candidate and logs model version, flags and strength per sample, so results repeat.
- Blind A/B listening by the author and 2 to 3 group members.
- Pass rule, to be set before listening: for example the processed clip is preferred in at least 80% of trials, the same words can be transcribed as from the original, and no "underwater", robotic or musical-noise artifacts are reported.
- DNSMOS (SIG, BAK, OVRL) is run as a screen only. It is trained for noise suppression, correlates weakly with babble removal, and does not judge dereverb. Listening decides.
- Operational checks per tool on the candidate host: real-time factor, peak RAM, cold-start time, output decodes correctly.
- Failure rule: an op that does not pass ships as "experimental" or is dropped. Dereverb may be dropped.

### Non-Goals

- Studio-grade restoration, real-time use.
- Recovering clipped wind recordings.
- Guaranteed removal of overlapping speech.
- Cleaning music or singing (denoisers damage music). Cleanup is scoped to speech, with a hint for music-heavy clips.
- A "reduce only" goal. Rejected by author: the target is removal as far as the technology allows.
- A "light" tier. Rejected by author: the target is removal as far as the technology allows. (See open decision 1: the proposed strength control conflicts with this.)
- Keeping the video track.

## Alternatives Weighed

| Option | Outcome |
| --- | --- |
| One combined "Clean up" button | Rejected by author: the three problems are different and need separate control. |
| "Reduce only" goal, "light" tier | Rejected by author: target is maximum removal. |
| Run AI models inside the Spring app | Rejected: 512 MB RAM host, PyTorch adds gigabytes (ADR-005 option B reasoning). |
| Run the whole chain on the worker, including FFmpeg ops | Rejected: copies the Java op-to-FFmpeg builder into Python, two code paths to keep in step. |
| Encode MP3 between stages | Rejected: each extra encode adds generation loss. |
| Resemble Enhance as the main model | Not chosen for the first stage: needs PyTorch, slow on CPU, generative so it can change the voice. Listed as candidate pending the spike only if a GPU-less run is acceptable. |
| noisereduce as the main model | Not chosen: stationary-noise method, weak on background voices. Useful only for fan noise, where `afftdn` already covers it. |
| `afftdn` or RNNoise as a dereverb | Rejected: they remove noise, not reverb. No FFmpeg dereverb filter exists. |
| Full-length preview first | Rejected for the first slice: costs as much as the real job. Segment preview is cheaper. |
| Strength tiers (light/medium/strong) | Open. Reviewers note the tiers triple the tuning and testing, and conflict with the author's rejection of a light tier. See decision 1. |
| Tool-specific models marked rejected now | Not done. Models stay "candidate pending spike" until tested. |

## Key Decisions & Staging for Next Steps

### Open decisions for the author

1. Strength control. Option (i): one setting per op ("strong", capped where the voice stays natural), with `params` already in the ops JSON so a dry/wet mix can be added later without a schema change. Option (ii): keep light/medium/strong. Recommendation: (i), unless the spike shows one setting does not fit both the hall and quieter recordings. If (ii) is kept, define the parameter each level changes (filter dB, model mix) and the default.
2. Pass thresholds in the definition of done.
3. Maximum clip length for cleanup (the 5-minute Demucs cap is not automatically valid).
4. Whether the worker host decision (ADR-005) comes before or after F6 Stage B.
5. Cleanup per input before merge (recommended) or on the merged result.
6. Whether a clip that is cleaned twice is blocked or only warned (recommended: warned).

### Decided so far

- Three separate ops, never a combined button.
- Removal is the goal, with natural voice winning any conflict.
- Cheap filters run inside Spring. Heavy AI runs on the separate worker.
- Output is always MP3.
- Spike on a real 30 s sample before building. Judged by listening, with the definition of done above.

### Staging

| Stage | Content | Estimate (reviewer estimates, not measured) |
| --- | --- | --- |
| S0 Spike | Sample set, script, DNSMOS screen, test `highpass`+`afftdn`, `arnndn`, DeepFilterNet (max two candidates), dereverb check, licence check, order-of-ops test. Time-box 8 to 12 h. Go/no-go gate after it. Store results (settings, notes) in the repo. | 8 to 12 h |
| S1 Filters in Spring, no worker | "Reduce wind and hum" and a baseline "Reduce background noise" (highpass, afftdn, arnndn), typed ops, ordered-op validation, segment preview using ADR-012 pattern, original/processed toggle in the UI | 20 to 30 h |
| S2 Shared worker | Only after ADR-005 host is verified. Generic worker contract, offline status, kill switch flag. Cost is shared with Demucs. | 25 to 40 h, shared |
| S3 AI noise and background voices | New worker job type, WAV intermediates, three-step job, previews on the worker | 15 to 25 h |
| S4 Dereverb | Only if the spike shows a real gain. Cut by default. | 10 to 20 h |

Total if everything is built: about 80 to 125 h (roughly 25 to 35% of the 300 to 420 h project budget), or about 50 to 75 h if the Demucs worker is built anyway. Commitment now: S0 and S1 only, about 30 to 40 h. S2 to S4 depend on the spike result and the host decision. If the spike fails for AI tools, S1 is the shipped feature and the rest is dropped.

### Next steps

1. Author records or picks the 30 s sample and the other sample clips, and asks the group for consent.
2. Run S0 and write the result into this brief.
3. After S0: add F6 to `feature-requests.md`, update `system-design.md` section 8, amend ADR-010 ("one lossy encode, not one process"), amend ADR-012 (`PREVIEW` kind), and decide whether ADR-005 is generalized or a new ADR covers non-Demucs worker jobs.
4. Verify all VERIFY items: FFmpeg `arnndn` build, model file licences, DeepFilterNet maintenance and install, host RAM and disk, worker host real-time factor.

## Update 2026-11-28: author answers
- Strength: three levels (weak, medium, strong) with original-versus-processed comparison. This replaces the "one capped setting" recommendation and the earlier rejection of a light tier.
- Order of operations: cleanup before volume and normalize, accepted.
- Preview: full-length, temporary, no quota, one at a time. Segment preview is not required because clips are at least 30 seconds.
- Effort: the author states time is not a constraint; staging S0 then S1 stays.
- Echo: the author wrote "remove it" for the echo risk. Meaning to be confirmed (drop dereverb, or drop it only if the spike fails).

## Update 2026-11-28 (later): echo dropped
- Echo removal (dereverb) is dropped by the author. Stage S4 is cancelled. F6 is two operations: reduce background noise, reduce wind and hum.
- Worker host: decided during testing, not before.
- Privacy: the author will arrange consent with the group (his friends).
- Strength levels map to model or filter parameters chosen in the S0 spike.
