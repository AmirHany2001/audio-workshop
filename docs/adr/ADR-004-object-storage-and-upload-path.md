# ADR-004: Object storage and upload path

**Status:** Proposed
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
Audio files are too big for the Neon free database (about 0.5 GB, VERIFY). Free web hosts have ephemeral disks. Upload limit is 50 to 100 MB per file. Vercel functions cap request bodies near 4.5 MB (VERIFY), so uploads cannot pass through Vercel.

## Decision
- Store files in S3-compatible object storage behind a `StorageService` port. Preferred: Cloudflare R2 (about 10 GB free, no egress fee; VERIFY limits and whether a card is required). MinIO in Docker Compose for development and tests.
- Phase 1 upload: multipart POST from the browser directly to the API (not through Vercel). Presigned direct-to-storage upload is a later optimization.
- Objects use server-generated UUID keys. The database stores the key, never a user-chosen path.
- Downloads are streamed by the API after an ownership check. No public URLs.

## Options Considered

### Option A: R2 (chosen)
Cost: free tier, VERIFY. Scalability: fine. **Pros:** large free space, S3 API works with MinIO. **Cons:** account setup, possible card requirement.

### Option B: Supabase Storage
**Pros:** easy. **Cons:** about 1 GB free and a per-file cap near 50 MB (VERIFY), which conflicts with the upload goal.

### Option C: Audio in PostgreSQL
**Rejected:** exhausts the free database quickly and slows backups.

### Option D: Local disk on the host
**Rejected for production:** ephemeral. Allowed only as a dev adapter.

### Upload path: multipart through API vs presigned
| Dimension | Multipart via API | Presigned PUT |
|---|---|---|
| Complexity | Low | Medium (needs a "complete" callback) |
| Free-host bandwidth | Uses it | Saves it |
| Learning value | Spring multipart config | S3 signing |

## Trade-off Analysis
Multipart keeps Phase 1 simple and teachable. Bandwidth and memory use on the free host are the cost; stream to storage instead of buffering the whole file.

## Consequences
- Easier: swapping storage, testing with MinIO.
- Harder: orphan objects (needs a sweep), keeping DB and bucket consistent.
- Revisit: presigned uploads if free-host bandwidth or memory hurts.

## Action Items
1. [ ] Verify R2 free limits and signup requirements
2. [ ] `StorageService` port with MinIO and R2 adapters
3. [ ] Orphan upload sweep (about 24 h)

## Update 2026-11-22: free-tier facts checked by web search (re-verify in Stage 0)
- Neon Free: 1 GB Postgres storage per project (older pages still say 0.5 GB), 5 GB egress a month. Suspended compute still counts. Source: https://neon.com/faqs/free-plan-limits-and-quotas
- Cloudflare R2 Free: 10 GB-month of Standard storage, 1 million Class A and 10 million Class B operations a month, free egress. Source: https://developers.cloudflare.com/r2/pricing
- Render Free web service: spins down after 15 minutes idle, ephemeral filesystem (lost on restart, redeploy and spin-down), no persistent disk, 750 instance hours a month; RAM figure conflicts between sources (512 MB or 256 MB); one third-party source says outbound SMTP ports are blocked. Source: https://render.com/docs/free
- Hugging Face Spaces CPU Basic: 2 vCPU, 16 GB RAM, about 50 GB non-persistent disk; whether free accounts may create Docker Spaces is unclear and must be checked on the live site. Source: https://huggingface.co/docs/hub/en/spaces-overview

## Update 2026-12-10: Chainguard MinIO verified
S1-11: the S3 adapter passes its full contract test (put, get, range, delete, 20 MB file) against `cgr.dev/chainguard/minio:latest`, with checksum calculation set to "when required". R2 itself was verified the same day: `S3StorageServiceR2Test` passed all 26 contract tests against a real bucket (checksum "when required", region `auto`, path-style on). R2 needs an R2 subscription on the Cloudflare account (free within 10 GB, 1M Class A and 10M Class B operations a month; overage is billed, not blocked).

## Update 2026-12-01: MinIO image for local development
The official `minio/minio` images were withdrawn from Docker Hub and quay.io (Oct 2025), and the pull failed in S0-2. Docker Compose now uses Chainguard's maintained build `cgr.dev/chainguard/minio:latest` (no shell, so no healthcheck). It is for local development only; production stays on Cloudflare R2. VERIFY the image still works on S3 operations when the storage task starts (S1-12 onward). Alternatives if it breaks: SeaweedFS or Garage.
