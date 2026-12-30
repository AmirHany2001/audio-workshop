# ADR-005: Demucs runs as a separate worker, outside committed scope

**Status:** Proposed
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
Vocal separation with Demucs needs roughly 3 to 8 GB of RAM and runs several times slower than real time on CPU (VERIFY on the chosen host). Free web tiers offer about 512 MB and a throttled CPU. Running it inside the Spring process would crash the API. The author wants the feature for the group.

## Decision
Demucs is a separate, pull-based worker with concurrency 1, a song length cap (about 5 minutes), and a hard timeout that kills the process tree. It claims `SEPARATE` jobs from the same `edit_jobs` table through an authenticated endpoint and reads and writes objects in the same storage. It is built after Stages 0 to 3 and only once a worker host is verified.

## Options Considered

### Option A: Separate worker on a verified host (chosen)
Candidates: Hugging Face Spaces free CPU (sleeps, needs its own HTTP interface and auth), Oracle Always Free ARM (capacity risk), the author's own machine as a pull worker. All marked VERIFY.
**Pros:** protects the API, reuses the job model. **Cons:** second deployment, host uncertainty.

### Option B: Inside the Spring process
**Rejected:** memory and CPU contention.

### Option C: Hosted separation API (paid)
**Rejected for now:** cost and sending user audio to a third party.

## Trade-off Analysis
The feature stays possible and isolated, but its schedule depends on a host decision. Cutting it from the committed scope protects the main release.

## Consequences
- Easier: the API stays small and stable.
- Harder: worker authentication, health checks, status when the worker is offline.
- Revisit: after Stage 3, compare the candidate hosts with a real test file.

## Action Items
1. [ ] Verify host RAM, sleep and time limits
2. [ ] Define the worker pull protocol and auth
3. [ ] Show clear status when the worker is offline

## Update 2026-11-22 (features F3 and F4)
- Input is the standard MP3 (ADR-010). The worker produces two stems (vocals and instrumental), converts both to the standard MP3 immediately and never stores WAV.
- Results are temporary `job_outputs` rows kept 24 hours until the user saves them (ADR-012). Saved results become normal clips.
- The 5-minute length cap stays, to verify on the chosen host. A longer clip (for example a 20-minute merge) is rejected with a clear message.
- The remix sliders (vocals and music levels) use the `MIX` operation from ADR-011. `MIX` itself does not need Demucs, so only the separation screen waits for this worker.

## Update 2026-11-28 (F6 cleanup, F9 instrument separation)
- Two separation modes (ADR-012): Mode A vocals plus music; Mode B vocals, drums, bass, guitar, piano and other. Leading plan: one 6-stem model run for both, Mode A derived by summing the five non-vocal stems on decoded audio (never on stored MP3s); a listening test in the spike decides, with `htdemucs_ft` for Mode A as the fallback. Strings and winds stay together in "other". Drums are one stem.
- The worker also runs the heavy part of audio cleanup (ADR-014). `edit_jobs.runner` says who may claim a job (`APP` or `WORKER`); `params` holds the mode and the pinned model id.
- Worker contract, written before coding: the worker never holds database or R2 admin credentials; it claims a job through an authenticated endpoint and receives presigned GET and PUT URLs for that job only; heartbeat about every 30 seconds so a live job is not requeued; at most 2 attempts for SEPARATE, only on crash or timeout; it kills the whole process tree on timeout, measures each stem with ffprobe, deletes its temporary files at start and in `finally`; stable error codes (worker offline, too long, timeout, model failed); a setting turns the feature off without a release.
- Limits: "5 minutes" is two limits, the longest song accepted (`max_separate_seconds`) and a job run-time limit set from a measured run (about 2 to 3 times the measured time, per mode). Concurrency is 1 with a shared queue, a queue-wait limit, a worker "last seen" status, and one active separation per user.
- A pull worker needs a process that keeps running. A host that sleeps and only wakes on HTTP may not suit pulling. The host and the pull method are decided when testing starts, using the spike below.
- Spike S0 before any code: run `htdemucs`, `htdemucs_ft` and `htdemucs_6s` on 2 or 3 of the author's songs on the candidate host and record wall time, peak RAM and first-load time here.
- Licence and supply chain: ADR-015.

## Update 2026-12-30: spike result and the author's decision

Spike on Modal (CPU, 8 cores, 8 GB; a GPU needs a payment method, which is not added). Two songs: one Arabic song
(3:09) and one orchestral track (6:43).

| Model | 3:09 song, separation only | 6:43 track, separation only |
|---|---|---|
| `htdemucs` | 74 s (about 0.01 USD) | not run |
| `htdemucs_6s` | 67 s | 132 s |
| `htdemucs_ft` | 213 s | 424 s |

Times include no queueing; start and upload added 40 to 120 s.

Decision (author, by ear):

- Two modes only. **Voice and music** uses `htdemucs` (two results). **Four parts** uses `htdemucs_ft` (vocals, drums,
  bass, other).
- No guitar or piano mode: the `htdemucs_6s` guitar and piano results were not clean enough. This replaces the six
  part "full split" wherever an older document mentions it.
- Strings and wind instruments stay together in "other"; neither model separates them.
- Separation runs on Modal, not on the author's laptop.

## Update 2026-12-30: the worker is called, it does not pull

Approved by the author. The pull protocol above is replaced: a process that keeps polling costs money on a
serverless host. The application calls the worker and later asks it for the state.

- `worker/app.py` (Modal): `POST /jobs` starts a job, `GET /jobs/{id}` reports `RUNNING`, `DONE` or `FAILED`. Both
  require a Modal proxy auth token, checked by Modal before our code runs.
- The request carries presigned URLs only (one GET for the song, one PUT per stem). The worker has no storage or
  database credentials, and the application needs no new inbound endpoint.
- Limits: song up to 5 minutes (checked again in the worker), one retry, at most two containers, 900 s per attempt.
  In the application (next slice): one active separation and 5 per day for each person.
- A real run in Modal containers with a 12 s test tone passed for both modes (not yet with a real song through
  presigned R2 URLs).
- Application side (built 2026-12-30, package `separation`, tables in V14): its own two tables and a small poller
  instead of the edit job queue, because a separation waits minutes on another machine and must not block edits. A
  result is `job_outputs` of ADR-012 under the name `separation_outputs`; saving a stem reuses its file as the clip's
  output (no copy). Settings: `MODAL_WORKER_URL`, `MODAL_PROXY_TOKEN_ID`, `MODAL_PROXY_TOKEN_SECRET`.

## Update 2026-12-31: the worker moved to a T4 GPU

A card was added (spend limit $0), so a GPU became possible. The same image and command on a synthetic 3:09 file:

| Model | 8 CPU cores | T4 and 2 cores |
|---|---|---|
| `htdemucs` | 43 s | 17 s |
| `htdemucs_ft` | 147 s | 48 s |

From Modal's list prices the T4 run costs about half as much per song. Times are separation only; a synthetic file is
faster on CPU than the real songs above, so compare the two columns, not this table with the earlier one. A whole job
of both modes passed on the T4 before deploying. To go back: `cpu=8.0` without `gpu` in `worker/app.py`, `-d cpu` in
`worker/separation_core.py`, then deploy.

