# Feature requests (collected 2026-11-22, before schema and ADR updates)

Each item gets: what it means, impact on existing decisions, effort, stage, and what must change in the docs. Nothing here is built yet.

## F1. MP3-only platform

Request: the whole product works with MP3 only. Users upload MP3. If a user has an MP4, it is first converted to MP3 and everything after that is MP3.

Assessment:
- Simplifies the product: one output format, predictable file sizes (about 1 MB per minute at 128 kbps), no "convert format" tool, no format column logic.
- MP3 is lossy: every re-encode loses a little quality. Rule: apply all chosen operations in one FFmpeg run from the uploaded file, and warn when a user edits an output again.
- MP4 to MP3 should happen automatically on the server as the first step of the job (extract the audio stream, encode to MP3), not as a separate screen. The video is discarded.
- Demucs accepts MP3 input; its WAV output is converted to MP3 at the end.

Impact on docs (to apply when the feature list is final):
- system-design.md: Stage 1 list loses "convert format"; "extract audio from mp4" becomes an upload rule.
- schema-design.md: `output_format` column removed; `ck` on upload type.
- New ADR-010: MP3 as the single format (encoder settings, re-encode policy, accepted inputs).
- Quota: sizes become predictable, output cap can be tightened.

Decided (author, 2026-11-22): accept MP3, MP4, and also WAV, M4A and similar audio files, all converted to MP3 as the first step of the job. Output is a fixed 192 kbps MP3. All conversions also normalize to one sample rate and channel layout (proposed: 44.1 kHz stereo) so any two clips can be merged.

## F2. Reuse saved clips as inputs (library, merge, further edits)

Request: edits already saved in the user's account stay usable. From a "my projects" list the user picks one or more saved clips (for example number 1 and number 3), puts them side by side, merges them, or applies any new edit to them.

Assessment:
- Fits the design: saved outputs are MP3 files owned by the user, so they are valid inputs for new jobs. This also resolves the open merge question from the brief: a merge's inputs are saved clips, not the deleted originals.
- What is saved is the rendered result plus a record of what was done, not an editable project. The original upload is deleted, so "edit again" means editing the saved result (second generation, lossy). The UI must say so.
- A derived clip is a new, independent file. Deleting or expiring an input does not break it. The inputs are kept only as provenance.
- New clip counts against the user's quota like any clip.
- Security: every input clip id in a request must be checked for ownership. A merge request that lists someone else's clip id must fail with 404.
- Race with retention: a clip that is an input of a queued or running job must not be purged. Purge skips such clips, or the job fails with a clear message.
- Merge needs matching audio parameters, which F1 guarantees by normalizing on conversion.

Impact on docs (when the feature list is final):
- schema-design.md: new table `clip_sources` (derived_clip_id, source_clip_id, position), both FK to clips, indexed; tombstones keep the FK valid.
- system-design.md: Stage 2 gets the library screen, multi-select, MERGE operation with an input list; ops model gains an input-clips list; job validation checks ownership and state of every input.
- New ADR-011: clip lineage and reuse (provenance only, new independent file, quota, expiry interaction).

Decided (author, 2026-11-22): at most 10 clips and 20 minutes total in one merge. Using a clip as an input does not renew its 30-day life. No "keep" button is planned unless the author asks for one later.

## F3. Vocal separation with a choose-what-to-save step

Request: when the user asks to separate vocals from music, the result is two files: music only (instrumental) and vocals only. The user previews both and chooses what to save: the music, the vocals, or both (which creates two saved clips). Nothing is saved automatically.

Assessment:
- Fits Demucs two-stem mode (vocals and no-vocals). It stays a separate worker (ADR-005), so this is a later stage that depends on a verified worker host. Rough effort 25 to 45 hours including the UI.
- New idea: temporary job results. The two stems exist as files before they are clips. They are not in "my projects" and do not count toward quota until saved.
- Convert both stems to the standard MP3 (192 kbps, same sample rate and layout) as soon as Demucs finishes. Never store WAV stems.
- Unsaved results expire after a short time (proposed 24 hours) and are swept by a cleanup job. The time lives in `app_settings`.
- Saving a stem turns the temporary object into a normal clip (state DONE, 30-day expiry, quota counted, lineage to the input clip from F2). Saving both creates two clips and needs two free slots. If only one slot is free the user can save one, with a clear message.
- Quota check at save time, plus a pre-check when the job is queued (at least one free slot, warn if fewer than two) so the user does not wait minutes and then cannot save.
- Preview plays inside the app through an authenticated stream. The audio endpoint must support HTTP Range requests so the player can seek.
- Input can be a fresh upload or a saved clip (F2). Length cap for separation (proposed 5 minutes, to verify on the worker host) means a long merged clip is rejected with a clear message.

Impact on docs (when the feature list is final):
- schema-design.md: new table `job_outputs` (job_id, kind VOCALS or INSTRUMENTAL, storage_key, size_bytes, expires_at, saved_clip_id nullable), indexed on job_id and on expires_at; setting `unsaved_result_ttl_hours`.
- system-design.md: API additions (list job outputs, stream an output, save an output); cleanup job for expired outputs.
- ADR-005: two-stem output and the temporary-results rule. New ADR-012: temporary job results and choose-to-save.

Decided (author, 2026-11-22): unsaved results are kept for 24 hours, then deleted.

## F4. Vocal and music balance (remix levels)

Request: change how loud the vocals are compared with the music in a song. Make the music louder and the words quieter, or the other way round.

Assessment:
- Cannot be done on a single MP3 with good quality. It needs the two stems from F3, then a different gain on each, then mixing them back into one MP3. So it depends on separation.
- Design it as a general `MIX` operation (overlay: sounds play at the same time, each input with its own gain), next to `MERGE` (concatenate: one after another) from F2. Then it also supports a theater need: a voice-over clip on top of background music.
- Two ways in: (a) on the separation result screen, sliders for vocals and music with a "save mix" button next to "save vocals" and "save music"; (b) from "my projects", select clips and choose mix.
- Preview in the browser with the Web Audio API (two players with a gain control each). This costs the server nothing and responds instantly. The server renders the final MP3 only when the user saves (FFmpeg volume plus mix, with a limiter or loudness normalization so boosted stems do not clip).
- Gain range proposed: 0 to 200 percent per track (0 = muted, 100 = unchanged), shown as percent in the UI and stored as dB or a factor. Large boosts of separated stems make separation artifacts audible, so the UI warns.
- Output duration for clips of different length: the longest input, shorter ones padded with silence. Start offsets are out of scope for now.
- Risk split: the `MIX` operation itself does not need Demucs, so build it with `MERGE` in Stage 2. Only the separation screen shortcut waits for F3.
- Rough effort: 15 to 25 hours (MIX operation, limiter, Web Audio preview, UI).

Impact on docs (when the feature list is final):
- system-design.md: Stage 2 gets `MIX` (with `MERGE`); Stage 4 gets the separation-screen shortcut; ops model has per-input gain.
- schema-design.md: `clip_sources` gains a `gain` column (default 1.0) and the operation kind; no other new table.
- ADR-011 (clip lineage and reuse) covers MERGE and MIX; ADR-012 covers temporary results and the save-mix choice.

Decided (author, 2026-11-22): gain range 0 to 200 percent per track. The user may mix any two or more saved clips, within the limit of 10 clips and 20 minutes total.

## F5. Google sign-in from the first auth stage

Request: Google login is not a later stage. A new user can create their account with Gmail from the start, the email is treated as verified, and after logging out they can come back with Google right away.

Assessment:
- Fits the design. `users.password_hash` is already nullable, so a Google-only account is possible. Email and password sign-up stays too.
- Google returns `email_verified`. When it is true the app sets `email_verified_at` and skips our own verification mail. If it is false or missing, the account is not trusted.
- Needs a new column on `users` (proposed `google_sub`, unique, nullable: Google's stable user id, not the email) and a CHECK that every user has a password hash or a Google id.
- Account linking: if a user signs in with Google and an email/password account with the same email already exists, link them only when that existing email is verified. Otherwise an attacker could pre-register someone's email and take over the account when the real owner signs in with Google.
- Invite-only still applies: a first-time Google user without an account must provide a valid invite code before the account is created. Returning users do not need one.
- The user must create a Google Cloud project with an OAuth client (free) and give the app its client id and secret through environment variables, never in the repository. The consent screen setup and publishing status need checking (VERIFY).
- Two ways to build it (decision belongs to ADR-003 and the OAuth lesson): (A) Spring Security's OAuth2 login with the Authorization Code flow on the backend, then our own JWT and refresh token are issued; teaches OAuth2 deeply, more work, roughly 15 to 25 hours. (B) The browser gets a Google ID token and the backend verifies it; simpler, roughly 8 to 12 hours, teaches less. Recommendation: A, because the author wants to understand OAuth2 for interviews.
- Logging out of the app does not log out of Google. Signing in again with Google is one click.
- Effort: the auth stage grows by about 15 to 25 hours.

Impact on docs (when the feature list is final):
- ADR-003: Google moves from "later stage" into the first auth stage; choose A or B.
- schema-design.md and database-reference.md: `users.google_sub`, CHECK on credentials.
- system-design.md: API gets `GET /auth/google` start and the callback (or `POST /auth/google` for option B), Stage 1 effort estimate rises.

Open questions: should a first-time Google user need an invite code (proposed yes)?

Decided (author, 2026-11-22): a first-time Google user needs a valid invite code. Build option A (Spring Security OAuth2 login with the Authorization Code flow on the backend, then our own JWT and refresh token).

## F6. Audio cleanup (noise, echo, wind and hum)

Full analysis: docs/brief-audio-cleanup.md (Goldfish review done 2026-11-28). Three separate operations in the Edit menu, never one combined button: reduce background noise, reduce echo, reduce wind and hum. Goal: remove as much as the technology allows while the voice stays natural. Free open-source models only. Light filters run inside the Spring app, heavy AI models on the separate worker (host not yet decided).

Decided (author, 2026-11-28):
- Strength control: three levels (weak, medium, strong), the user chooses one and can compare with the original before saving. This reverses the earlier "no light tier" position.
- Fixed order of operations: cleanup before volume and normalize.
- Preview: full-length preview (not a short segment), kept temporary, not counted in quota, one at a time on the server.
- Cleanup clips are never shorter than 30 seconds, so segment-preview concerns do not apply.
- Time budget for this feature is not a constraint for the author; staging still starts with the spike.

Open: whether to drop the echo operation (author answered "remove it", meaning to be confirmed); pass thresholds; maximum clip length for cleanup; worker host decision order; cleanup per input before merge; warn when cleaned twice; sample recording and group consent; button labels.

F6 later decisions (author, 2026-11-28):
- The echo removal (dereverb) operation is dropped completely. F6 now has two operations: reduce background noise, and reduce wind and hum. (The creative Echo/Reverb effect that ADDS an echo, listed in Stage 2, is a different tool and is unchanged.)
- The host for the AI worker is decided later, when testing starts; finding a free server is accepted as part of that work.
- Group members are the author's friends and consent will be arranged by the author.
- Strength levels (weak, medium, strong) are implemented by parameters we choose and test in the spike, for example a blend between original and processed audio or a model attenuation limit, and by filter settings for wind and hum.

F6 answers (author, 2026-11-28):
- Maximum clip length for cleanup: 10 minutes.
- Pass bar, cleanup per input before a merge, warning (not blocking) when a clip is cleaned twice, and starting with the spike then the in-app filters: accepted as proposed.
- Button labels: both languages (see F7).
- The author can record the sample set now. The files stay outside the repository (a private samples folder excluded from git) until the group agrees.
- The creative Echo/Reverb effect that adds an echo (Stage 2) stays.

## F7. Arabic and English interface

Request: the site works in Arabic and English. Error messages and success messages are available in both languages.

Assessment:
- Interface strings live in translation files (React side, for example react-i18next) with right-to-left layout for Arabic. Layout must be tested in both directions from the first screen, so it is built in from the start and not added later.
- The backend returns a stable error code and a translated message chosen from the user's language (Spring MessageSource plus the `Accept-Language` header or the saved preference). The frontend can also translate from the code, so a missing server translation does not break the screen.
- Emails (verification, password reset, deletion reminders) are sent in the user's language. This needs a saved language per user: `users.preferred_language` (`ar` or `en`), chosen at sign-up and changeable in settings. A Google sign-in user starts from the browser language.
- Dates and numbers follow the chosen language (Arabic-Indic digits are optional; decide in the UI stage).
- Terms of use and privacy text exist in both languages.
- Every new feature adds strings in both languages, and a check in CI can fail the build when a key exists in one file and not the other.
- Rough effort: 15 to 25 hours across backend, frontend, and emails (estimate, not measured).

Impact on docs (when the feature list is final): schema (`users.preferred_language`), system-design (error envelope with code plus message, email templates per language), ADR for internationalization, frontend plan (i18n library, RTL).

## F8. Limits per account

Request: the shared friends account needs larger limits than the default. The admin can change the limits for each account separately, later, without a release.

Assessment: add nullable per-account overrides (clip count and total bytes) that replace the defaults in `app_settings` when set. Effort is small. The default values stay in `app_settings` (ADR-009).

## F9. Instrument separation (one Separate button, two modes)

Full analysis: docs/brief-instrument-separation.md (Goldfish review done 2026-11-28). One Separate button with two modes. Mode A: vocals and music (two outputs). Mode B: vocals, drums, bass, guitar, piano and "other" (strings, winds, synths and the rest together). Results are temporary (24 hours), previewed, then saved selectively or used in MIX. Engine: Demucs (candidate), private non-commercial use only. Worker host undecided. A spike (8 to 12 hours) on the real host and on the author's own songs comes before any code.

Decided (author, 2026-11-28):
- Strings and winds stay together in "other". Drums are one stem. Splitting the drum kit is not required.
- Private, non-commercial use only. The weights licence is unresolved and is reopened only if that ever changes.
- Mode names shown to the user, Arabic and English: "غناء + موسيقى" / "Vocals + music", and "فصل كامل" / "Full split" (without the track counts).
- One model versus two: decided by listening tests in the spike; default is to try one 6-stem model first.
- Worker host and the way it gets jobs: decided when testing starts.

Open (explained to the author, answers pending): how temporary stems enter MIX (recommended: a nullable `source_output_id` on `clip_sources`), saving selected stems all-or-nothing (recommended), preview approach (recommended: one stem at a time plus a browser-side mix preview of at most 3 stems), the cap on unsaved results per account (recommended 5 jobs, set in `app_settings`), lineage of saved stems (recommended: each stem clip points to the source clip).

F9 decisions (author, 2026-11-28, later):
- One versus two models: try one 6-stem model first; the spike listening test decides.
- Temporary stems may be used as MIX inputs directly (nullable `source_output_id` on `clip_sources`). Only the mix is saved.
- Saving selected stems is all-or-nothing. Temporary stems stay for their full 24 hours whatever else the user does, so the user can delete clips to free slots and then come back and save them.
- Preview: one stem at a time, plus a browser-side mix preview of at most 3 stems.
- Cap on unsaved results: 10 per account (setting in `app_settings`, overridable per account, F8).
- Worker host and lineage: defaults accepted (host decided at testing time; each saved stem is an independent clip pointing to the source clip).
- Open for later: a "quick mix" screen where several files are uploaded and mixed directly without first taking quota slots.

Decided (author, 2026-11-28): no "quick mix" screen. To mix two uploaded files, the user uploads both (each becomes a saved clip), mixes them from "my projects", saves the mix, and may delete the inputs afterwards.

## F7. More effects and ready-made sound effects (author, 2026-12-21)

Request: besides the planned Stage 2 tools (pitch, EQ, echo/reverb, reverse, loop), the author wants **both** kinds of "sound effects": (1) processing effects that change the clip's own sound (chorus, compressor and similar), and (2) ready-made sounds (clap, door, hit) that can be laid over a clip.

Assessment:
- Kind 1 is the same pattern as the Stage 1 tools: a typed operation, an FFmpeg filter (`chorus`, `acompressor`, `flanger`, `aphaser`, `agate`...), validation of the numbers, a control on the edit screen. Low risk. The final list is chosen with the author when the slice starts.
- Kind 2 needs a **library of sounds** and a **licence** for each (only public-domain or properly licensed sounds, recorded in `docs/licences.md`), plus a way to place a sound at a time position. It uses `MIX` (overlay with per-input gain) and needs a start offset per input, which `clip_sources` must carry. Build it after `MIX`.
- **The edit screen will not hold this many tools.** Today the tools are listed one under the other (5 now, about 15 after Stage 2). The author decided (2026-12-21) this must be redesigned before the list grows (groups or tabs, a tool picker, a search or favourites); the author will say how when we reach that screen. Planned as the first piece of Stage 2 UI work, before adding tools beyond a few. See `frontend-design.md`.
