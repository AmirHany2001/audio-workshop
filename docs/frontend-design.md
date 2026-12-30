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

## Privacy notice and terms of use

`/privacy` and `/terms` are public pages (`features/legal`). The text lives in `content.ts` (English and Arabic), written from what the code really does, and shows the version date. The version must match `app.legal.terms-version` / `privacy-version` in `application.yml`, which is what a new account records as accepted. The footer links to both on every page, and the register checkbox (and the Google sign-up form) link to them in a new tab through `TermsLabel`, so a half-filled form is not lost. Google's consent screen needs a public privacy link to be published.

## Header and the check-your-e-mail screen (after the first production test)

- Signed in, the header has the page tabs (Clips, Admin, Account) next to the logo and the language switch and **Sign out at the far end**, so nobody hits Sign out while switching tabs. On a phone the tabs wrap to their own row.
- The "Check your e-mail" screen has one clear next step, **"I confirmed it, sign in"**; resend is a quiet link below it. The words "I already have an account" stay only on the register form, where they make sense.
- The confirmation page tells a person who opened the link on another device to go back and sign in. When the link is opened in another tab of the same browser, that tab sends a `BroadcastChannel` message and the waiting screen moves to sign in by itself. Nothing is asked of the server, so no address is revealed (L128 for the other-device case).

## Account page (S1-29)

- **Route** `/account` (behind `RequireAuth`), link "Account" in the header. Data from `GET /me` (now with `hasPassword`).
- **Sections:** your account (e-mail, sign-in method), language (saved with `PATCH /me` as well as applied at once), password (change form: current, new with the live rule list, repeat; hidden with an explanation for a Google-only account), devices ("Sign out everywhere", with a dialog), and the danger zone (delete).
- **Change password:** `POST /me/password`; success signs every device out (this one too, L116) and shows the sign-in page with a notice. A wrong current password shows the server's message and counts toward the lock (5 failures, 15 minutes).
- **Sign out everywhere:** `POST /me/logout-all`; an access token already issued may work up to 15 minutes (L115).
- **Delete account:** two steps (a warning that lists what goes, then the confirmation). Password account: type the password. Google-only: type the e-mail, shown ready to copy; the button stays disabled until it matches. `DELETE /me`; the server's message is shown if it refuses (wrong text, lock).
- **Deliberate sign-outs explain themselves:** `signOut(notice)` keeps the reason in the auth provider; `RequireAuth` sends the person to `/login` with that notice instead of a "come back to this page" address.
- **Moved to `shared/password/`:** the password rules, the live checklist and the new-password schema, because both the auth and the account features use them.

## Admin page (S1-30)

- **Route** `/admin`, inside `RequireAuth` and `RequireAdmin` (reads `GET /me`; anyone who is not ADMIN is sent to `/clips`). The header shows an "Admin" link only to the admin. This is only what is displayed; the server checks the role on every call.
- **Four tabs:** Accounts (search by e-mail, paged; badges for admin, Google-only, unconfirmed, suspended until, banned; counts and size only), Invites (create with note and uses, the new code is shown once with a copy button, list with state and who used it, revoke after confirming), Bans (ban an address with no account, lift a ban), Log (the audit lines, newest first).
- **Account actions:** send the password link, send the confirmation again, suspend (1, 3, 7, 30, 90 or 365 days, reason), lift, ban (reason), delete (the e-mail must be typed; the button stays disabled until it matches). Nothing is offered on an administrator's row. The server's message is shown when it refuses.
- **Moved to `shared/format.ts`:** `formatBytes`, `formatDuration`, `formatDate`, now used by clips and admin.

## Library: choosing, merging and renaming clips (Stage 2, slice 1)
- Each clip card has a checkbox (`features/clips/ClipCard.tsx`). Only DONE clips can be ticked; once something is ticked, a disabled box says why in words ("Only finished clips can be joined", or the 10 place limit). The ticked ids are kept in the order of ticking (that is the first merge order) and a clip that disappears or stops being DONE drops out by itself while the list refreshes.
- `SelectionBar` (sticky under the list) says "Selected: n" (`role="status"`), has Merge (needs 2) and Clear. The MIX button comes with the mix screen, not before.
- `MergeDialog`: rows with up, down, **repeat** (the same clip right after itself) and remove; an overlap slider 0 to 5 s (default 2 s, remembered for the browser session); a name field that starts as "Merged" / "مدموج"; the length of the result calculated with the server's formula; the server's rules shown as text before sending (fewer than 2 or more than 10 places, a clip shorter than twice the overlap, more than 20 minutes, no room for another clip). The rules are in `mergeModel.ts`, with tests. The server stays the judge: its error message is shown as it comes.
- The title of the new clip is chosen by the person (the server uses "Merged" or "Mix" when none is sent). The names of the source clips are never put in the title; they are stored in `clip_sources` and may be shown later as a short grey line.
- **Rename** on every clip that is not queued or working: an inline field and Save, `PATCH /clips/{id}`. The server refuses a name that is empty or over 200 characters, and a clip that a job is writing (409).
- Not built here: dragging to reorder (the arrows work with a keyboard and a screen reader), a focus trap in the dialog (Escape closes it), the mix screen.

## Mix screen (Stage 2, slice 2)
Route `/mix?clips=id1,id2` (ids in the address so a refresh keeps the page), code in `features/clips/mix/` (a sub-feature of clips, because the module rules forbid one feature importing another). The "Mix" button of the selection bar works from ONE ticked clip, because a mix may be a clip plus ready-made sounds.
- **Rows** (`MixRow`): kind tag (Clip or Sound), name, M (mute), S (solo), repeat, remove, a level slider 0 to 200 percent, and "Starts at": a number in seconds with two buttons that say what they do in words, "Earlier 0.1 s" and "Later 0.1 s" (they move the row in TIME; nothing is reordered, everything in a mix plays together). Typing "12,4" or "12.4" works; text that is not a number goes back to the old value. Under each row, its picture on a shared timeline that always runs left to right, also in Arabic (time is not mirrored); the picture is an SVG path of 300 peaks.
- **Heard rows:** a muted row is silent, and when any row is solo every row that is not solo is silent. The silent rows are NOT sent to the server: what is heard is what is made (`audible` in `mixModel.ts`). The server rules are shown as text before sending (at least two heard rows, at most 10, at least one of the user's own clips, at most 20 minutes, room for one more clip).
- **Sounds** (`SoundPicker`): grouped by category (category names translated: `sound.category.*`), a play button to hear one, and "Add" which puts the sound where the **playhead stands** (the author's decision: stop the preview at the moment you want it, then press Add).
- **Preview** (`mixPlayer.ts`, the only file that touches Web Audio): each different clip or sound is fetched and decoded once at 22.05 kHz (half the memory of 44.1 kHz) and cached; a soft limiter (a compressor near -1 dB) stands in for the server's limiter, so the preview is close but NOT identical to the result (a line says so). Over 15 minutes of clips the preview is switched off (memory) and the mix can still be made. Changing a level, mute or solo is heard at once; changing a start restarts from the playhead. The playhead follows `AudioContext.currentTime`; a position slider (keyboard friendly) seeks.
- **Timeline above the rows** (`Timeline.tsx`, added after the author's first try): the picture of the longest clip, the playhead (click the picture or drag the round handle), and every ready-made sound as a **tag standing at its second** with a dotted line down through the picture, so the place of an effect is visible and not only a number. The tag is dragged sideways in steps of 0.1 s (`useBlockDrag`, pure maths in `mixModel.draggedStart`), or moved with the arrow keys (Shift = 1 s) because it is a slider for the keyboard. The number in the row, the Earlier/Later buttons and the tag are one value (`startMs`), so they always agree. The block in each row's own lane (clips too) is draggable the same way. A drag stays inside the timeline as it was when the drag began, so nothing jumps under the pointer; to push a row past the current end, type the number. Touching a tag highlights its row below.
- **Make the mix** sends `POST /clips/mix` with `{inputs:[{clipId|soundId, gain, startMs}], title}`, then goes back to My clips where the new clip waits in the queue.
- Tests: the rules in `mixModel.test.ts`; the screen in `app/mix.test.tsx` with a fake player. **Real sound is not covered by automatic tests** (jsdom has no Web Audio): it is in the manual test plan.

## Edit screen redesign, slice 1 of 5 (built 2026-12-22)
Built: the category names as floating text with the scarlet wave under them (`CategoryTabs.tsx`, the numbers the author approved), the tools of a category flying in from the side the wave travelled to (mirrored in Arabic), a detail line with the numbers of the chosen tool, and the **chain of chips**: every tool that is on is a numbered chip (press to edit, ✕ to remove) in the order the server applies them. **The order of the chips is fixed, not rearrangeable** (decided: the server always applies trim, speed, fade, volume, normalize; a rearrangeable chain would show one thing and do another). Tools are `aria-pressed` buttons, categories are a real tab list with arrow keys. Only categories that have tools are listed: "Cut and level" (trim, fade, volume, normalize), "Tone" (speed) and "Sounds" (a link to the Mix screen with this clip, because sounds are laid in MIX). The one Apply button is unchanged. Still to come, in this order: 2 the new tools (pitch, reverse, loop, EQ, echo; the "Effects" category appears), 3 the preview of an excerpt (see below), 4 the self-drifting background waves, 5 polish after the author's try.

### Slice 2: the new tools (built)
"Tone" now has speed, pitch (-12..12, never 0, starts at +2) and the equaliser; "Effects" has echo, reverse and loop (2..10, starts at 2). The equaliser shows three simple sliders (low = bands 31..250 Hz, middle = 500..2000, high = 4000..16000), each setting its group together and showing the group's average, with "Ten separate bands" for the rest. Echo has three ready choices (light 150 ms/0.25, room 250/0.4, big hall 600/0.6, room first) above the two sliders. The result length counts speed, loop and the echo's tail like the server does, and reverse or loop over 10 minutes is refused on screen. Under the fade fields a line says in words where the fades will be. The player above does not apply pitch, reverse, loop, equaliser or echo, and the screen says so (the preview is slice 3).

### Slice 3: hear it first (built)
`PreviewPanel.tsx` under the chips: **one "Preview" button** (the author tried three, "start", "end", "playhead", and found they did the same thing on a short clip and were noise on a long one). It plays up to **20 seconds** of the result from where the waveform's playhead stands (untouched: the start; near the end: the last 20), and says which seconds when that is not the whole result. The audio is decoded once (`decodeMono.ts`, the whole clip at 22.05 kHz, mixed to one channel, so clips over 15 minutes have none), then `preview.ts` (pure, tested) computes the window itself: trim, reverse, loop, equaliser (the same peaking filters, 0.7 octave), the server's one-repeat echo, linear fades, volume and a peak limiter. Speed is applied by the audio element with `preservesPitch`, so the delay and fades are stretched by the factor in the computation. **Pitch and normalize cannot be imitated: the buttons are off and name the tool.** Any change to the tools removes the old preview. The note under it says it is close, not identical.

### Slice 4: the background waves drift on their own (built)
`ParallaxWaves.tsx`: each wave slides sideways without end (32 s and 27 s for one repeat of the wave, opposite directions, about the speed of the prototype the author approved), by exactly one repeat, so the loop has no jump. The scroll still moves them too, on an outer box, because two movements cannot share one element's `transform`. CSS animation only (no work per frame in JavaScript); still with reduced motion. Looked at in a browser on the landing page: both move, in opposite directions, and cover the width.

### Slice 5: three ready-made effects (built)
Noise gate and compressor (in "Cut and level") and chorus (in "Effects"), chosen by the author from six candidates (flanger, phaser and distortion were left out). Each has three strengths (gentle, medium, strong) and no other numbers. API: `NOISE_GATE`, `COMPRESSOR`, `CHORUS` with `level` `LIGHT`/`MEDIUM`/`STRONG`; the numbers live in `FfmpegCommandBuilder`. Fixed order: ... loop, noise gate, equaliser, compressor, chorus, echo, fade ... (the gate comes before anything that would raise the hiss). The chorus filter lowers the level and adds a short tail, so the server raises it back and cuts the tail. The operation limit of one request went from 10 to 13 (one of each kind). The preview imitates all three approximately.

### Slice 6: clean noise (built)
"Clean noise" in "Cut and level": `DENOISE` with `level` `LIGHT`/`MEDIUM`/`STRONG` (the model mixed at 0.6, 0.8, 1.0; the screen starts at strong, the version the author heard and chose). It runs first, right after the trim. No preview. Tried on the author's own voice mixed with a wind recording: a high-pass and FFmpeg's `afftdn` did not lower the wind in the pauses at all; the three RNNoise models lowered it by 10 to 15 dB; the author chose the "beguiling drafter" model. No separate de-wind or de-hum tool was built.

### Preview decision (author, 2026-12-22)
A preview is needed. Plan: it plays a SHORT excerpt in the browser, not the whole clip: the start after a fade in, the end of a fade out, two seconds around each trim point, otherwise about 10 s from the playhead. It exists only when every chosen tool can be heard in the browser (trim, volume, fade, reverse, loop exactly; EQ, echo and speed approximately; pitch and normalize not at all): otherwise the button is disabled and names the tool that blocks it. A line says it is close, not identical. A server-made excerpt (a `PREVIEW` job) is the later answer for the blocked tools.

## Open design problem: the edit screen has too many tools (decided 2026-12-21)

The edit screen stacks every tool under the others. With 5 tools it is fine; with the Stage 2 additions (about 15, plus sound effects) it is too long. Needs a redesign before Stage 2 adds tools: group the tools (for example Cut, Level, Tone, Effects, Sounds), or tabs, or a picker. The author will say how when we reach it. The BandLab splitter reference (memory: stem-screen-design-reference-bandlab) is a style guide for the mixer rows, not for this problem.

### Direction chosen for it (author, 2026-12-21, from a live prototype)

- Tools are floating text, no boxes or borders. They are grouped in categories (Cut and level, Tone, Effects, Sounds) shown as floating text in a row.
- Switching category: a thin scarlet wave under the category names glides to the chosen one, and the new tools fly in from that side (mirrored in Arabic), one after another. The chosen tool has a small scarlet line under it, no box. Hover lifts the tool a little.
- **Numbers the author approved by eye** (the first values hurt his eyes, the second were too slow): wave ripple speed `3` (phase = seconds x 3), ripple height 3 (in a 14px tall rail), 3.5 waves across the width, glide 0.75 s with `cubic-bezier(.45,.05,.25,1)`, tools fly in 55px over 0.65 s with 80 ms between them. Wave stroke 2px, scarlet at 95% opacity.
- Time based (not per frame), so it is the same speed on every screen. Everything stops with `prefers-reduced-motion`.
- The two background waves (`ParallaxWaves`) should also drift on their own, slowly (about 26 s and 40 s per cycle, opposite directions), not only on scroll. Not built yet; the author liked it, to be done with this screen or earlier.
- **Decided (author, 2026-12-21): collect, then apply once.** The user picks tools and sets their values; each becomes a chip in a chain under the tools (for example Trim, then Fade, then Volume; removable and re-orderable, since the order changes the sound); one Apply button sends the whole list in one request (`ops` is already a list) and makes one new clip. Why: every Apply re-encodes the MP3 (quality loss each time), each result counts against the clip quota, each job costs server time, and the order matters. The price is that the result cannot be heard before Apply; answered later with a quick browser preview for simple tools and the `PREVIEW` job type of the plan.
- **Decided (author, 2026-12-21): the self-drifting background waves are built together with this screen**, not before.

## Every upload is prepared by itself (author, 2026-12-22)
Found on a phone: a file that was only uploaded could not be mixed or merged (those need a finished clip), the pill was greyed with no reason, and the edit screen linked to the mix screen anyway. Chosen: the server converts every upload to a standard MP3 clip at once (`ClipUploaded` event, `UploadPreparation`, the normal job queue). The clip can then be played, downloaded, merged and mixed; it lives 30 days with reminders. The Sounds link shows only for a finished clip.

## Stage 4: the separation screen (built 2026-12-30)
A "Split" button on every finished clip opens `/clips/:id/separate`. Two choices (voice and music, or four parts), then one button. While the server works, the screen asks again every 5 seconds and can be left. The result: one play button and position slider for all parts, and a row for each part with M, S, a level and "Save" (which makes a normal clip). It reuses the mix player (`mixPlayer.ts`). Looked at in a browser with a fake API, in English on a wide screen and in Arabic on a phone width. Not yet tried with the real worker.
