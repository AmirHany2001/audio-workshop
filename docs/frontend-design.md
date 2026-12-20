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

## Sign in and register (S1-26)

- **Libraries:** `react-hook-form` with `zod` for forms (rules in one schema per form; messages are translation keys), TanStack Query for server data (`registration-mode` now, clips later).
- **API client** (`shared/api/client.ts`): one place for every request. Adds `Authorization`, `Accept-Language` and the `X-Requested-With` marker; on 401 renews once (single flight) and repeats once; reads the error envelope into `ApiError` (`code`, translated `message`, `fieldErrors`, `retryAfter`). The access token is in memory only (`tokenStore.ts`).
- **Session** (`shared/auth/`): `AuthProvider` restores the session with `POST /auth/refresh` at load, shows a "waking the server" message after 4 seconds, guards routes (`RequireAuth`, `RedirectIfSignedIn`), returns to the page the person wanted (`safeRedirect`: inside paths only), and signs out of every tab of the browser through a `BroadcastChannel`.
- **Registration:** two steps (e-mail and password, then invite code and terms). The invite field follows `GET /auth/registration-mode` (`INVITE_ONLY` shows it, `OPEN` hides it, `CLOSED` shows a closed page). To open sign-up later: change `registration_mode` in `app_settings`, no deploy.
- **Remember me:** a checkbox on sign in; see L93 and Q161. Google sign-in is always 14 days (L95).
- **E-mail links:** `/verify-email#token=...` and `/reset-password#token=...`, read once, removed from the address bar.

## Clips and upload (S1-27)

- **List:** `GET /clips` with the quota (clips and bytes, "X of Y", a worded warning above 90%). Cards show state, length, size and "kept until"; a failed clip shows a translated reason from its `errorCode`.
- **Polling:** TanStack Query `refetchInterval` returns a delay only while a clip is queued or processing (2 s, 4 s after 10 refreshes, 8 s after 20) and `false` otherwise; it pauses while the tab is hidden.
- **Upload:** `shared/api/upload.ts` (XMLHttpRequest, progress, cancel by `AbortController`, one renewal on 401). One file at a time. The page checks extension, empty and size first; the server decides.
- **Play and download:** through a blob (L99), released after use. **Delete:** a confirm dialog (`shared/ui/ConfirmDialog`), `CLIP_BUSY` shown as the server's message.
- Not here yet: the Edit button (screen 4), renaming (L103).

## Edit screen (S1-28)

- **Route:** `/clips/:id/edit` (behind `RequireAuth`), reached from the Edit button on a card (UPLOADED, DONE, FAILED).
- **Audio it shows:** the uploaded file before the first edit (`GET /clips/{id}/source`, new), the last result after (`/download`). Above 50 MB nothing is fetched and the number fields are enough (L108). A FAILED clip has no preview.
- **Tools** (`Tools.tsx`): five switches (trim, speed, fade, volume, normalize); a tool that is off sends nothing. The numbers live in one `Draft` object; `editModel.ts` (pure) turns it into the request `ops`, computes the result length and lists the problems (nothing chosen, bad range, too short, bad fade) with the same rules as the server's `OperationValidator`.
- **Waveform** (`EditorWave.tsx`, wavesurfer.js with the Regions plugin): a draggable region is the trim; dragging updates the number fields and typing moves the region. Preview only: speed and a volume cut are heard; the saved result comes from the server (L109).
- **Sending:** `POST /clips/{id}/edits` answers 202; the page switches to a busy view and asks `GET /clips/{id}` (same delays as the list) until DONE or FAILED. Server refusals (422, 409) show the server's translated message.
- **A new result resets the tools** (the component is keyed by clip, state and `doneAt`), because the old numbers belonged to the old audio.
- Not here yet: rename (L103), unsaved-changes warning (L112), "keep the original" (L111).
