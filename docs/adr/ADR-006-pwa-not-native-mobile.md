# ADR-006: Installable PWA first, no native mobile app

**Status:** Accepted
**Date:** 2026-11-21
**Deciders:** mouri2001

## Context
Time budget is limited and the group may use phones. An editor needs the network, so offline editing has little value. A React Native app would double the frontend work.

## Decision
Build one React web app with a manifest and responsive layout so it can be installed to the home screen. No offline editing and no React Native app. The API stays client-agnostic so a mobile client could be added later.

## Options Considered

### Option A: Installable PWA (chosen)
Complexity: low. Cost: none. **Pros:** one codebase, no store review. **Cons:** limited background and file integration on iOS.

### Option B: React Native app
Complexity: high. **Rejected:** large extra effort for little gain at this scale.

### Option C: Server-rendered UI (Thymeleaf with htmx)
**Pros:** no CORS or two-host cookie problems. **Cons:** the author wants React for the CV. Kept as a fallback if hours run short.

## Trade-off Analysis
Reach on phones is slightly weaker than a native app, but the time saved goes into the backend, which is the main learning goal.

## Consequences
- Easier: one UI, simple deploy on Vercel.
- Harder: phone file picking and download behavior must be tested.
- Revisit: only if users need background processing notifications on phones.

## Action Items
1. [ ] Responsive layout from the first screen
2. [ ] Web manifest and icons
3. [ ] Test upload and download on a real phone
