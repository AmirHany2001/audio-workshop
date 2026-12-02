# ADR-015: Licences and the private non-commercial scope

**Status:** Accepted
**Date:** 2026-11-28
**Deciders:** mouri2001

## Context
The author asked to know about licences before building, so that no feature has to be cut at the end. Research on 2026-11-28 found: Demucs code is MIT, but the licence of the pretrained weights is unresolved (model cards say MIT; a discussion on the original Hugging Face repository says the weights are for research and cites the MUSDB18 dataset terms, which allow educational use only and require permission for commercial use). LarsNet weights are CC BY-NC 4.0. Community checkpoints for strings, winds and guitar state no licence. The author decided the tool is for himself and his friends only, free, and set commercial questions aside until they ever apply. This is not legal advice.

## Decision
- The project is private and non-commercial: no payments, no public sign-up, no sharing features, no public catalog. Clips are private to their owner.
- Models used must have a documented licence that allows this use. Code and weights licences are checked separately and recorded in `docs/licences.md` and, later, in a committed `THIRD_PARTY_NOTICES.md`.
- Demucs weights are used under the unresolved status "private non-commercial use only". "Private use" here is a scope decision, not a licence grant.
- No public launch, sharing feature, open sign-up or paid use before the weights licences and the music copyright position are rechecked first. This is a hard stop recorded here.
- Supply chain: pin versions of Demucs, PyTorch and Python in the worker image; download weights once from the official source; record SHA-256 in a committed lock file; refuse to start on a mismatch; never download at runtime; never load a checkpoint from an unknown author (PyTorch pickle files can run code when loaded; use `weights_only` loading if the pinned versions support it, VERIFY).
- Terms of use state that users are responsible for the rights to the files they upload (ADR-001).

## Options Considered

### Option A: Private scope, documented licences, hard stop before going public (chosen)
**Pros:** no surprise at the end, small legal surface. **Cons:** limits what the project can become without more work.

### Option B: Replace Demucs with a model whose weights are clearly licensed for commercial use
**Not chosen now:** no such model with the same quality was found; reconsidered if the scope ever changes.

### Option C: Ignore the weights licence question
**Rejected:** the author asked to avoid late surprises.

## Trade-off Analysis
Keeping the scope private makes the unresolved weights licence a low risk. Growing the project would reopen this ADR first.

## Consequences
- Easier: building without legal blockers for the current scope.
- Harder: a public version needs licence work and possibly different models.
- Revisit: before any change of scope.

## Action Items
1. [ ] `docs/licences.md` kept up to date as dependencies are added
2. [ ] `THIRD_PARTY_NOTICES.md` when code exists
3. [ ] Checksum lock file for model weights in the worker image
