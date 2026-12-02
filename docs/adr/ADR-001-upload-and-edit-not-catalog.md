# ADR-001: Upload-and-edit tool instead of a music catalog or link fetching

**Status:** Accepted
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
The first idea was a Spotify-like platform fed by Jamendo. The real users are theater people who need clips and vocal separation of well-known songs and old ads. Streaming or downloading commercial music without a licence is infringement, and fetching audio from YouTube or Spotify links on the server circumvents those platforms' terms and produces derived copies of copyrighted works. Jamendo tracks carry per-track licences, and ND tracks cannot be edited at all.

## Decision
The product is a private editing tool. Users upload files they already have, edit them, and download the result. The server never fetches audio from links, never streams or catalogs commercial music, and offers no sharing, public links or discovery. Jamendo is out of scope.

## Options Considered

### Option A: Upload-and-edit (chosen)
| Dimension | Assessment |
|---|---|
| Complexity | Low to medium |
| Cost | Storage only |
| Legal exposure | Lowest of the options: operator hosts private user files, not a catalog |
| Fit with users | Solves the real work (cut, separate, adjust) |

**Pros:** no catalog to license, small surface, teaches file handling and jobs.
**Cons:** the user must obtain the file themselves; stored uploads still make the operator a host.

### Option B: Catalog from Jamendo
**Pros:** legal source, search and streaming to learn. **Cons:** few famous artists, ND/NC licence limits editing and any paid tier, does not solve the users' need.

### Option C: Paste a YouTube/Spotify link
**Pros:** convenient. **Cons:** circumvents platform terms, server downloads the work, breaks often. Rejected and will not be built.

## Trade-off Analysis
Convenience is traded for a much smaller legal and maintenance burden. A friends-only audience and private storage reduce the remaining exposure; they do not remove it.

## Consequences
- Easier: scope, licensing, testing with the user's own files.
- Harder: users must bring files; terms of use must say the user owns the rights.
- Revisit: if the tool ever opens to the public, add stricter caps, takedown process and legal review.

## Action Items
1. [ ] Terms of use and privacy text (user confirms rights to uploads)
2. [ ] Takedown contact in the app
3. [ ] No sharing endpoints in the API
