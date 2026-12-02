# ADR-014: Audio cleanup operations (background noise, wind and hum)

**Status:** Proposed (depends on the spike and on the worker host, ADR-005)
**Date:** 2026-11-28
**Deciders:** mouri2001

## Context
The author records speech with the microphone close to the mouth, with several people talking behind and sometimes a fan, light wind and a mildly echoing room. He wants as much removal as the technology allows with a natural voice. Echo removal was dropped. Full analysis: docs/brief-audio-cleanup.md. Background voices can only be partly removed, because speech overlaps the voice; removal strength trades against voice change.

## Decision
- Two separate operations in the Edit menu: `DENOISE` (background noise and background voices) and `DEWIND` (wind, rumble, fan and mains hum). Never one combined button. Labels exist in Arabic and English (ADR-013).
- Each operation has three strength levels (weak, medium, strong). The user chooses one and compares with the original before saving. A level is a resolved set of parameters (filter dB or a blend between original and processed audio) chosen and tested in the spike. Only the enum and the resolved parameters are stored with an ops version, never a model name, so a model swap does not break old records.
- `DEWIND` runs inside the Spring app with FFmpeg filters (`highpass`, `afftdn`, a notch filter where needed). `DENOISE` starts as `arnndn` inside the app (VERIFY the FFmpeg build includes it and the model file licence). A stronger AI model (candidate: DeepFilterNet, VERIFY) runs on the worker only after the spike and the host decision.
- Job with an AI stage has three steps: (1) FFmpeg decodes to a temporary WAV and applies trim, (2) the AI stage reads and writes WAV, (3) FFmpeg applies the remaining operations and encodes the MP3 once (ADR-010). The temporary WAV never leaves the worker disk and is deleted at the end.
- Fixed order: trim, cleanup (wind and hum first, then noise), EQ, speed, fade, then volume, normalize, limiter. The server validates the order or sorts it. Normalizing before cleanup would raise the noise.
- Cleanup applies to each input clip before a merge. Cleaning a clip twice shows a warning and is not blocked.
- Maximum clip length for cleanup: 10 minutes (`max_cleanup_seconds`). The author's clips are at least 30 seconds long.
- Preview: a full-length temporary result (`PREVIEW` job, `job_outputs.kind = PREVIEW`, TTL about 1 hour, no quota), one in flight per user, original and processed played as a toggle at the same position. Each strength change runs a new preview.
- Free open-source models only. Code and weights licences are checked separately before integration (ADR-015, docs/licences.md). Models that cannot be installed reproducibly in about 2 hours are dropped.
- Definition of done (author sets the numbers before listening): a frozen sample set (the author's 30-second recording, a babble plus fan clip, a wind clip, a clean-speech clip to detect damage, a music or laughter clip to detect false positives), blind A/B listening by the author and 2 to 3 friends, preferred in at least 80 percent of trials, the same words understood, no robotic or "underwater" sound. DNSMOS is a screen only. An operation that does not pass ships labelled experimental or is dropped.
- Staging: S0 spike (8 to 12 hours) and S1 in-app filters (20 to 30 hours) are committed. The worker stages depend on the spike result and the worker host.

## Options Considered

### Option A: Two operations, three levels, filters in app, AI on the worker (chosen)
**Pros:** matches what the author asked for, cheap part ships without the worker. **Cons:** AI part waits for the host decision and may fail the pass bar.

### Option B: One combined "Clean up" button
**Rejected by author:** the problems differ and need separate control.

### Option C: Echo removal (dereverb)
**Rejected by author:** dropped. No free FFmpeg filter exists and candidate models are heavy.

### Option D: Run all AI models inside the Spring app
**Rejected:** about 512 MB RAM and PyTorch adds gigabytes.

### Option E: Encode MP3 between stages
**Rejected:** every extra encode adds generation loss.

## Trade-off Analysis
The author wants maximum removal; the honest limit is that strong settings change the voice. Three levels let the user decide per recording.

## Consequences
- Easier: the fan and wind case ships early with no worker.
- Harder: ordering rules, a worker pipeline with temporary WAV files, preview cost, the sample set and listening tests.
- Revisit: after the spike, decide which model (if any) goes to the worker.

## Action Items
1. [ ] Author records the sample set and agrees consent with the friends in it; the files stay outside git
2. [ ] Spike S0 with a go or no-go gate
3. [ ] Add `DENOISE`, `DEWIND`, strength enum and ops version to the ops model
4. [ ] Write the pass bar numbers before listening
