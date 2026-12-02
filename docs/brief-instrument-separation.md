# F9: Instrument Separation

**Author:** mouri2001
**Date:** 2026-11-28
**Status:** Concept brief. Nothing is built. Every external fact marked VERIFY is unchecked (researched 2026-11-28 from memory and web notes; none confirmed against the primary source).
**Related docs:** F3 (vocal separation) and F4 (MIX) in `feature-requests.md`; ADR-005 (Demucs worker); ADR-009 (quota); ADR-010 (MP3 as single format); ADR-011 (clip lineage, merge and mix); ADR-012 (temporary job results); `schema-design.md`.

## Overview

F9 extends F3. The user presses one "Separate" button and picks one of two options:

- **Vocals + music** (Mode A): two stems, vocals and everything else together.
- **Full split** (Mode B): six stems: vocals, drums (the whole kit as one stem), bass, guitar, piano, and "other".

Terms used here:

- **Stem**: one separated audio track, such as vocals or drums.
- **Mode**: the user's choice on screen. **Model**: the Demucs weight set that runs. A mode maps to a model on the server. The client never sends a model name.
- **"Other"**: a leftover stem. It holds strings, winds, synthesizers and anything the model did not put in the other five stems. It is not guaranteed to contain only those instruments.
- **Bleed**: sound from one instrument leaking into another stem.
- **Quota slot**: one saved clip counts as one slot (ADR-009).
- **Temporary result**: a stem kept for 24 hours that is not yet a clip (ADR-012).

Flow, reusing F3 and F4: pick a clip, press Separate, wait for the job, preview the temporary stems, then either save chosen stems (each becomes a normal clip and uses one quota slot) or send stems to MIX (F4) with sliders and save the mix as one clip. Unsaved stems are deleted after 24 hours.

Author decisions that set the scope:

- Strings and winds stay together in "other". Separating them is out of scope.
- Drums are one stem. Splitting the kit into kick, snare and so on is not required.
- The feature is for private use only (the author and a few friends, non-commercial).

## Analysis

### Engine (candidate, pending test)

Demucs (code under MIT, VERIFY) is the candidate. The models in question are `htdemucs` (4 stems), `htdemucs_ft` (4 stems, fine-tuned, a bag of 4 models, roughly 4 times slower, VERIFY) and `htdemucs_6s` (6 stems, VERIFY). The 6-stem model's guitar and piano stems are widely reported as weaker than the other stems (VERIFY by listening). Output is 44.1 kHz stereo, which matches the app's standard format (ADR-010).

Open question that decides the design: can one 6-stem run serve both modes? Mode A would then be vocals plus the sum of the other five stems. This is the leading simplification and must be settled by a listening test, not on paper. If 6-stem vocals are clearly worse than `htdemucs_ft` or `htdemucs` vocals, Mode A uses its own model.

If Mode A is derived, derive it in the worker from decoded audio (WAV or float) before MP3 encoding, then encode once. Do not sum already-encoded MP3 stems: that adds a further lossy encode and can clip. A worker can also compute "music" as the original minus vocals. Choose one in the test.

### Worker host feasibility (all VERIFY)

ADR-005 still lists the host checks as open. F9 makes them harder:

- `htdemucs_6s` and especially `htdemucs_ft` use more CPU time than the 2-stem path. A 4-minute song on a free 2-core CPU may take from several minutes to over half an hour (reviewer estimate, not measured). Peak RAM is estimated at 2 to 4 GB; ADR-005 says 3 to 8 GB.
- The "5-minute cap" must be written down as two separate limits: the maximum song length accepted (ADR-012, `max_separate_seconds`) and a job run-time limit. Set the run-time limit from a measured run, for example about 2 to 3 times the measured time, per mode.
- A pull worker must be a running process that polls. A host that sleeps and only wakes on HTTP (Hugging Face Spaces free tier, VERIFY) may not suit pulling. The author's own machine or Oracle Always Free (VERIFY) fit pulling better. This must be decided in the host check, not here.
- Cold start (loading weights) is paid per job on a sleeping host and must be measured. The UI must show "waiting for worker" separately from "processing".
- Concurrency is 1, so the queue is shared by all users. A queue-wait limit (for example 30 minutes, then fail with "worker offline") and a worker "last seen" status are needed.

Gate: measure `htdemucs`, `htdemucs_ft` and `htdemucs_6s` on one 4-minute song on the real candidate host (wall time, peak RAM, first-load time) before any F9 code. Record the numbers in ADR-005.

### Schema and job changes (delta over F3)

- **Job parameters.** `edit_jobs` has no parameter field. Add `params JSONB` (mode and the pinned model id actually used) with a CHECK that a SEPARATE job has a valid mode. Storing the model on the job keeps results traceable after a model change.
- **`job_outputs.kind`.** The CHECK allows only `VOCALS` and `INSTRUMENTAL`. Widen it to add `DRUMS`, `BASS`, `GUITAR`, `PIANO`, `OTHER`. All names fit `VARCHAR(12)`. Keep `VARCHAR` plus CHECK (the schema rule), not a PostgreSQL enum. If the first migration is not yet applied, edit it; otherwise add a migration that drops and re-adds the CHECK under an explicit name. Mode A keeps `INSTRUMENTAL`; Mode B uses `OTHER`. The result screen reads the job's mode.
- **Saving several stems.** ADR-012 assumes two outputs. Add one "save selected" call taking a list of output ids, in one transaction: lock the user row, lock the outputs in id order, check slots and bytes for all of them, create all clips or none. If there are too few slots, return the free count and the number needed so the UI can say "2 free slots, choose up to 2 of 6". A six-stem 5-minute song is about 43 MB of the 100 MB byte quota and 6 of 10 slots (reviewer estimate from ADR-009 sizes). Saved stems should get readable titles such as "Song - drums".
- **MIX from temporary stems.** `clip_sources.source_clip_id` points only to clips (ADR-011), so temporary stems cannot be MIX inputs today. Options: add a nullable `source_output_id` with an exactly-one-of CHECK (recommended), or require saving first (costs quota slots, defeats the purpose). Whichever is chosen needs an ADR-011/012 note, and the 24 h cleanup must skip outputs used by an active MIX job. MIX should accept N inputs, not two.
- **Temporary storage.** Up to 6 MP3 stems (about 43 MB for 5 minutes) for 24 hours per job. Temporary results do not count toward quota, so add a cap on unsaved results per user (for example 3 jobs). Upload all stems under one job prefix and mark the job DONE only after all stems are uploaded and all rows are inserted in one transaction. On retry, delete the earlier attempt's objects first. Cleanup tolerates already-missing objects. A request for a stem after expiry should answer "expired", not a bare "not found".
- **One active job per clip.** The existing rule means Mode A and Mode B cannot run on the same clip at once. That is intended.
- **Doc edits needed once decided:** `schema-design.md` (CHECK, `params`), ADR-012 ("up to two rows"), ADR-005 ("two stems"), F3 text, `database-reference.md`, `system-design.md` quota pre-check wording.

### Worker contract (must be written before coding)

The worker never holds database or R2 admin credentials. It claims a job through an authenticated endpoint and receives presigned GET and PUT URLs for that job only. It sends a heartbeat (about every 30 seconds) so a live job is not requeued. Retries: at most 2 attempts for SEPARATE, only on crash or timeout, not on bad or too-long input. It kills the whole process tree on timeout, measures each stem's duration with ffprobe, and deletes its temporary files at start and in `finally`. Stable error codes for the UI: worker offline, too long, timeout, model failed. A setting to turn F9 off without a release is cheap and worth having.

### Licence and supply chain

- Demucs code is MIT (VERIFY). The weights licence is unresolved: model cards say MIT, but a discussion on the original Hugging Face repository says research-only, citing the MUSDB18 dataset terms (educational use only). "Private use" is a scope decision by the author, not a licence grant. The author and assistant judged the risk low for private, non-commercial use among friends. This is not legal advice. If the app ever becomes public or commercial, this question is reopened first.
- Pin the Demucs, PyTorch and Python versions in the worker image. Download weights once from the official source, record SHA-256 in a committed lock file, bake them into the image or install, and refuse to start on a mismatch. Do not download at runtime.
- Demucs and PyTorch load model files with pickle. A malicious file can run code when loaded. Therefore load only the pinned official files, never a checkpoint from an unknown author, and use `weights_only` loading if the pinned versions support it (VERIFY).
- Keep a `THIRD_PARTY_NOTICES.md`: Demucs (MIT), PyTorch (BSD), FFmpeg (state the build and its licence), and the weights licence marked "unresolved; private non-commercial use only".
- Add one ADR line: no public launch, sharing feature or paid use without rechecking the weights licence. The author has set commercial questions aside until that ever applies.

### Quality expectations

Expect vocals, drums and bass to be usable. Expect guitar and piano to be weaker, and expect bleed between guitar, piano and "other". A song with no piano can still yield a quiet, near-empty piano stem; the UI may flag empty stems. Every saved stem is MP3 at 192 kbps, so it has been lossy-encoded again after separation. The training data is mostly Western music, which fits the author's songs (over 90 percent); quality on other music is not promised. Mode B is labelled "experimental" in the UI, with a "may contain bleed" note on guitar and piano.

### UX

- Names on screen: "Vocals + music (2 tracks)" and "Full split (6 tracks)", with one sentence of guidance.
- Result screen is the F3 screen generalized to a list of stems: per-row play, a save checkbox, a gain slider for MIX, and a counter "needs N of M free slots".
- Preview one stem at a time, plus "play the mix". Six parallel streams are heavy for a free host and browsers keep them poorly in sync. Decide between server-rendered mix preview and client-side decode once with local gain; state the cost of the choice.
- Show worker state (online, offline, waiting) and queue position. Limit each user to one active separation job.
- No "save all" button at first; selection with the slot counter is enough.

## Goals vs. Non-Goals

### Goals

- One Separate button, two modes, on the existing job, temporary-result and MIX systems, without a second result system.
- Mode A gives vocals and music; Mode B gives vocals, drums, bass, guitar, piano and other.
- Selective save of any stems that fit the quota, and MIX of stems with sliders.
- Pinned, checksummed model files and a notices file.

### Definition of done (listening tests on the author's own songs)

Write the pass rule before listening. Test set, 7 songs: dense rock or pop with drums and guitar; acoustic guitar with voice; piano ballad; electronic or synth-heavy; a song with strings or winds; a song of about 5:00 (at the cap); a song of about 5:30 (must be rejected before queueing).

- **Mode A:** on at least 5 of 6 accepted songs the vocals stem has no clearly audible drums or bass and the music stem has no clear lead vocal. Backing-vocal bleed is acceptable. Vocals plus music does not clip.
- **Mode B:** drums, bass and vocals are usable on at least 5 of 6 songs. On the guitar and piano songs, the dominant instrument lands in the right stem, or Mode B ships labelled experimental if the author accepts it. Strings and winds land in "other". If Mode B fails on most songs, hide it behind a setting and ship Mode A alone, or Mode B without guitar and piano.
- **System checks:** each stem's duration is within 50 ms of the input; killing the worker mid-job leads to a retry, and a third failure gives a clear message; saving 3 stems with 2 free slots returns an error with no partial rows; saving races with cleanup without a live clip pointing at a deleted object; after 24 h rows and objects are gone; with the worker offline the right message shows; a wrong weights checksum stops the worker.
- Measured wall time, peak RAM and cold-start time are recorded for both modes on the chosen host.

### Non-Goals

- Splitting strings from winds. Rejected by author: no trustworthy model exists and the author does not need it.
- Splitting the drum kit into kick, snare, toms and cymbals. Rejected by author: a whole drum stem is enough.
- Training or fine-tuning models.
- Commercial use, public signup, or any promise of clean stems.

## Alternatives Weighed

| Option | Outcome |
| --- | --- |
| One 6-stem model (`htdemucs_6s`), Mode A derived by summing five stems | Leading candidate. One weight set, one run, one test set. Not yet accepted: the vocals may be worse than a dedicated 4-stem model. Decided by the listening test. If summing is used it is done on decoded audio, not on stored MP3s. |
| Two models: `htdemucs_ft` (or `htdemucs`) for Mode A, `htdemucs_6s` for Mode B | Fallback if 6-stem vocals test worse. Costs two weight files, two checksums, two cold starts, two memory profiles and two sets of tests. `htdemucs_ft` is about 4 times slower (VERIFY); drop it if it cannot finish in a tolerable wait. |
| Run both models for every job | Rejected: doubles CPU time on a free host for no extra output. |
| Mode A only (F3), Mode B later | Valid staging, not a rejection. Used as the staging below. |
| Community strings/winds checkpoints (ZFTurbo Music-Source-Separation-Training issue #1, e.g. an MDX23c model) | Rejected: weak (SDR about 4.4 on a very small validation set, trained on 97 pairs), no licence, Google Drive downloads, and an unknown `.ckpt` can run code on load. Strings and winds stay in "other" (author decision). |
| ACMID repository | Rejected: it ships dataset-cleaning classifiers, not separators (VERIFY). |
| LarsNet drum-kit split | Rejected by author: not required. Technical note: weights are CC BY-NC 4.0, which fits private use but adds a second model and second licence. |
| DrumSep community weights | Rejected: no documented licence, unknown provenance. |
| Require saving stems before MIX | Rejected: uses quota slots just to try a mix and defeats temporary results. |
| Save a stem set as one zip or one clip | Not chosen: stems must be usable as normal clips and in MIX. A "mix" save already gives the one-clip case. |
| Pluggable engine interface | Rejected: one model name in config and in job params is enough for this project size. |

## Key Decisions & Staging for Next Steps

### Decided

- Strings and winds stay together in "other".
- Drums are one stem.
- Private, non-commercial use only; the weights licence question is recorded and reopened only if that changes.
- Reuse `job_outputs`, the F3 save path and MIX; no second system.
- The server maps mode to an allowlisted, pinned model. Weights are verified by checksum before load; unknown checkpoints are never loaded.

### Open decisions for the author

1. One 6-stem model for both modes, or two models (decided by the listening test).
2. Worker host and how it gets jobs (polling process versus wake-up call). This is the host check in ADR-005.
3. How temporary stems enter MIX (`source_output_id` recommended).
4. Save selected stems all-or-nothing (recommended) or partial success.
5. Preview approach: server-rendered mix or client-side decode.
6. Cap on unsaved results per user and the run-time limit per mode.
7. Whether the stem set carries one lineage group or six separate clip lineages (ADR-011).

### Verification checklist (all unchecked)

Demucs model names, stem lists and relative speed; weights licence text; RAM and time per song per model on the real host; free-tier limits of the candidate hosts and whether they sleep; whether `weights_only` loading works with the pinned versions; FFmpeg build licence; LarsNet and ACMID facts.

### Staging

Hour figures are reviewer estimates, not measurements, at about 2 h/day, on top of F3, and assume the host works. Reviewers' totals ranged from about 25 to 40 h (single model) to 60 to 90 h (two modes with full worker and MIX work); the middle of that range is the planning figure. If the first host fails, add 10 to 20 h.

| Stage | Content | Estimate |
| --- | --- | --- |
| S0 Spike (before any code) | Host check; run the three models on 2 or 3 songs; blind listen to settle the model question; record time, RAM, cold start; check weights licence text and checksums | 8 to 12 h |
| S1 Mode A | `params` column and mode on submit; worker contract (claim, heartbeat, complete, fail, presigned URLs, tree kill, offline status); queue-time slot warning | 25 to 35 h (shared with F3 worker work) |
| S2 Mode B | Widened `kind`; 6-stem worker path; pinned weights and checksum check; N-stem result screen with "experimental" labels | 10 to 15 h |
| S3 Save and MIX | Save-selected call with quota response; N-input MIX including temporary stems; cleanup guards; system checks | 12 to 18 h |
| S4 Acceptance | Listening tests per the definition of done; timeout tuning; `THIRD_PARTY_NOTICES.md`; ADR update | 8 to 12 h |

S0 and S1 are committed first. S2 to S4 depend on the S0 result and can be dropped without wasting S1. Optional later experiments with no commitment: LarsNet drum split, and a strings-versus-winds test in an isolated sandbox.

### Next steps

Run S0. Then update `feature-requests.md` (add F9), `schema-design.md`, ADR-005, ADR-011 and ADR-012, and add a short ADR on the weights licence and private-use constraint. Changes to the body of this brief should be made in place; use a short dated change log at the end for author answers.
