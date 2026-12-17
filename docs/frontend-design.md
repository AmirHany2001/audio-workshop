# Frontend design (as built)

Stack: React, TypeScript, Vite, React Router, TanStack Query (added with the first API screen), react-i18next, Motion. Tests: Vitest, Testing Library. Checks: oxlint, Prettier, dependency-cruiser, `npm run check`.

## Decisions (2026-12-17)
| Topic | Decision |
|---|---|
| Theme | Dark. Background `#0E1B1B`, cards `#16302F`, Pine Blue `#297373`, mint `#CEDFD9`, Mauve `#673C4F`. Scarlet `#FF3A20` only on the SPLIT cut line, the playhead and the main button. |
| Languages | English by default (not the browser language), Arabic by a switch, saved in `localStorage` (`split.language`). `<html lang dir>` follows it. The brand word stays Latin and left to right. |
| Fonts | IBM Plex Sans and IBM Plex Sans Arabic, self-hosted through `@fontsource`. |
| Motion | Title split, waveform, parallax waves, reveal on scroll. Off for people who ask for reduced motion. More later. |
| Styling | CSS Modules and CSS variables. Logical properties (`inset-inline`, `margin-inline`) so right to left needs no second stylesheet. |
| Structure | `app/` (routes, layout), `features/<name>/`, `shared/` (api, i18n, ui, motion). Features import `shared` only, never each other (checked by `npm run boundaries`). |

## Order of screens
Home (done), sign in and register, clips and upload, editor, account and delete account (see L85).

## Rules for later screens
- The access token stays in memory only. The refresh cookie `aw_refresh` renews it at page load (header `X-Requested-With`).
- One API client adds the token, sends `Accept-Language`, renews once on 401 (a single renewal shared by parallel requests) and reads the error envelope.
- Show the server's translated message; use the `code` only for special cases.
- Render may need up to two minutes to wake: show a waking-up state with motion, not a blank page.
- Play downloads from a blob (L47).
