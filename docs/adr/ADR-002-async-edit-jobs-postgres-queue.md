# ADR-002: Asynchronous EditJob with a Postgres-backed queue

**Status:** Accepted
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
Edits run FFmpeg and later Demucs. Free hosts have request timeouts (about 100 s, VERIFY), small memory and may restart or sleep. Load is tiny (about 5 users), so the concern is per-job memory and CPU, not throughput. One reviewer argued that a synchronous trim is simpler; the others preferred one pipeline for all stages.

## Decision
Every edit is an `EditJob` row. A worker claims jobs with `SELECT ... FOR UPDATE SKIP LOCKED` and runs them on a bounded executor (1 or 2 threads). The client polls the clip status. Stuck `PROCESSING` jobs past the timeout are re-queued with an attempt counter. No Redis, RabbitMQ or Kafka.

## Options Considered

### Option A: Postgres jobs table + bounded executor (chosen)
| Dimension | Assessment |
|---|---|
| Complexity | Medium |
| Cost | None extra |
| Scalability | Enough for hundreds of users |
| Familiarity | Teaches transactions and locking |

**Pros:** survives restarts, one service, same pipeline for Demucs later. **Cons:** polling UI, hand-written claim logic (or use JobRunr or db-scheduler).

### Option B: Synchronous request-thread processing
**Pros:** simplest for the first trim. **Cons:** timeouts and memory spikes on free hosts, needs a second pipeline for Demucs.

### Option C: Redis or a message broker
**Pros:** standard pattern. **Cons:** extra service to host, no benefit at this scale.

## Trade-off Analysis
A small polling UI and some queue code is the price for restart safety and a single pipeline. Option B is a fair choice if the first milestone must ship faster, because Stage 1 trim takes seconds.

## Consequences
- Easier: retries, status, adding Demucs.
- Harder: testing concurrency, never holding a DB transaction open across an FFmpeg call.
- Revisit: if a second instance runs, add a lock library or rely on SKIP LOCKED only.

## Action Items
1. [x] Author chose Option A (async)
2. [ ] Define job states and attempt limits in the schema
3. [ ] Spike one trim job end to end in Stage 0
