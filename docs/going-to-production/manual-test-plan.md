# Manual production test plan (the author and Claude, before any friend sees the app)

Use this when the backend and the frontend are finished. It is the short path through `checklist.md`: what must be
true before we test together, what we test, and what must be true before the first friend gets a link.
Status: `[ ]` open, `[x] date` done. Who does it is written in brackets: **author** (money, accounts, secrets, SQL on
the real database) or **Claude** (code, config in the repository, checking).

## A. Preparation (before the test)

1. [ ] **author** Buy the domain (Claude re-checks that the name is still free first; see `hosting-and-costs.md`
   for candidates and prices).
2. [ ] **author** Resend: create the account, add the domain, add the SPF and DKIM records at the DNS host, wait for
   "verified", create an API key.
3. [ ] **author** Render environment: `MAIL_PROVIDER=resend`, `RESEND_API_KEY`, `MAIL_FROM` (an address on the verified
   domain), `APP_FRONTEND_BASE_URL` (the real frontend URL). The author types the secrets himself.
4. [ ] **author** Google Cloud: create an OAuth client of type Web. Authorized redirect URIs:
   `http://localhost:5173/api/v1/auth/oauth2/callback` and `https://<frontend-domain>/api/v1/auth/oauth2/callback`.
   Put `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` in `.env` and in Render. Add yourself as a test user.
5. [ ] **author** Remove the old `APP_BENCH_TOKEN` variable from Render.
6. [ ] **Claude** Point CORS (`app.cors.allowed-origins`), the cookie settings and the Vercel rewrite at the new domain.
   Check that the frontend has the pages the e-mails and Google link to: `/login`, `/verify-email`, `/reset-password`,
   `/auth/callback`.
7. [x] (done 2026-12-20: `UPDATE users SET role='ADMIN'` on Neon; the Admin tab appeared after a page refresh) **author** Create the first admin on Neon (there is no seed in production). Claude writes the exact commands;
   the author runs them: set `registration_mode` to `OPEN`, register the owner account, run
   `UPDATE users SET role = 'ADMIN', email_verified_at = now() WHERE email = '...'`, set `INVITE_ONLY` back.
8. [x] (done 2026-12-20; upload, four tools and download worked on production) **author** Render storage variables (do NOT set them earlier): `STORAGE_TYPE=s3`, `STORAGE_ENDPOINT`
   (`https://<account-id>.r2.cloudflarestorage.com`), `STORAGE_REGION=auto`, `STORAGE_BUCKET=spilt`,
   `STORAGE_ACCESS_KEY`, `STORAGE_SECRET_KEY`. The author types the values himself. The Cloudflare account must still
   have the R2 subscription active (payment method on file). Then do section C0.
9. [ ] **Claude** After every push that changes configuration or startup code, read the Render deploy log (not only
   `/actuator/health`): the S1-11 deploy failed at startup because the storage folder was not writable in the
   container, and no test could show it. Lesson: tests run as an ordinary user in a writable folder; production does not.
10. [ ] **Claude** Confirm the latest `main` is deployed (Render shows Live on the newest commit) and `/actuator/health` is UP.

11. [ ] **Claude** In the deployed container check that `ffmpeg -version` and `ffprobe -version` both work as the app user (not root), and that `libmp3lame` is listed by `ffmpeg -encoders` (limitation L36). The CI installs ffmpeg itself, so it cannot show a problem in the image.

## B. Measurements (write the numbers in `hosting-and-costs.md`)

- [ ] Render cold start: seconds from the first request after sleep to a normal answer.
- [ ] Login time on Render (BCrypt strength 10 on 0.1 CPU). Change `app.security.bcrypt-strength` only if it is too slow.
- [ ] The refresh cookie in Firefox and Safari (today only Chromium was tested).
- [ ] The Google state cookie (`JSESSIONID`, path `/api/v1/auth/oauth2`) survives the start and the return through the
  Vercel rewrite (ADR-003 check 5). This is the most likely place for the first real failure.

## C00. Quota (after the upload endpoint, S1-14)
- [ ] Start several large uploads at the same moment: the ones that do not fit get the clear "limit reached" message,
  and no account ever ends with more clips or bytes than its limit (check the clip list and the database).
- [ ] Change a limit in `app_settings` as admin and confirm it applies within about 15 seconds (L31).

- [ ] **Real upload on Render (S1-14, L40):** upload a 5 MB mp3, then a 100 MB wav, from the browser (needs the frontend). Note the time and watch the Render Metrics memory graph: it must stay below 512 MB and the app must not restart. Then close the tab in the middle of a big upload and confirm the clip list shows no stuck clip after a minute (L44).
- [ ] Upload a renamed text file (`notes.mp3`), a silent video and a 15-minute recording: each must give its own clear message in both languages.

- [ ] **Download and delete (S1-15):** after a real edit exists, download the MP3 in the browser, seek in the player, close the tab in the middle, delete the clip, and check in the Cloudflare bucket that the objects are gone and the "X of Y used" figure dropped. Try the delete message in Arabic and English.

## C0. Storage (after S1-11)
- [ ] With R2 configured on Render: upload, download, delete one real file and check the object appears and disappears in the R2 dashboard.
- [ ] Restart the Render service and confirm the file is still there (this is what the local adapter could not do).

## C. Manual scenarios (do each one in the browser, with a real mailbox)

Accounts and mail
- [ ] Admin creates an invite code (`POST /admin/invite-codes`); the code looks like `XXXX-XXXX-XXXX`.
- [ ] Register with the code; the verification mail arrives in seconds (check spam too); the link opens `/verify-email`
  and verifies; login works. Before verifying, login answers "confirm your e-mail".
- [ ] Open the confirmation link on a phone while the laptop waits on "Check your e-mail": the phone says to go back and sign in; the laptop's "I confirmed it, sign in" works (L128). Open the link in another tab of the same browser: the waiting tab moves to sign in by itself. (Done once on 2026-12-20: mail arrived in seconds.)
- [ ] Signed in: Sign out is at the far end of the header, away from the page tabs.
- [ ] Register again with the same address: the answer looks the same, the owner gets the "someone tried to register" mail.
- [ ] Resend the verification mail; the old link stops working; a second click within a minute sends nothing new.
- [ ] Wrong password 5 times: the account locks with a wait time; a correct password during the lock does not unlock.
- [ ] Forgot password: mail arrives, link opens `/reset-password`, new password works, the old password and the old
  sessions (second browser) stop working. The same link a second time is refused.
- [ ] Change language in the account settings; the next e-mail arrives in that language; API errors follow the page language.

Sessions
- [ ] Close the tab, reopen: still signed in (refresh cookie). Logout, then the back button: signed out.
- [ ] Phone browser: login, refresh, logout.

Google
- [x] (2026-12-20, production: Google sign-in as the admin account worked: account chooser, a clean consent screen with the privacy and terms links and no "unverified" warning, then My clips with the Admin tab; the account had no `google_sub` yet, so it was linked by rule 3. Still to test: Cancel, a second Google account without an invite, and the sign-in a second time.) Google login for a user that already has `google_sub`: lands on `/auth/callback?status=ok`, then is signed in,
  and no token is visible in the URL or history.
- [ ] Press Cancel at Google: lands on the frontend with a clear error, nothing is created.
- [ ] New Google user (no account): lands on the invite step; wrong code is refused with a clear message and the form
  stays usable; a good code creates the account and signs in; no verification mail is sent.
- [ ] A Google account whose e-mail matches a VERIFIED password account: signs in and the password still works too.
- [ ] Pre-hijack check: register a password account for a second address you own and do NOT verify it; sign in with
  Google for that address; the invite step appears; after it, the old password no longer works.
- [ ] Wait more than 10 minutes on the invite step, then submit: a clear "sign in with Google again" message.
- [ ] Registration mode `CLOSED` and `OPEN` behave as described (closed refuses; open asks only for the terms).

Everything else built by then: upload, edit, download, quotas, retention, Arabic and English, right-to-left layout.

## D. Before the first friend gets a link

- [ ] **author** Recheck the Demucs weights licence and the music copyright position (ADR-015). Hard stop: nothing is
  shared, not even with friends, before the author has decided and knows his own position.
- [ ] **Claude** GitHub Actions runs `./mvnw verify` on every push.
- [ ] **author** Decide what friends are told: trial phase, invite only, what may be uploaded, who to contact.
- [ ] **author** Every scenario in section C passed; failures are fixed or written in `known-limitations.md`.
- [ ] **Claude** Open items of `checklist.md` marked `trial` are done or consciously postponed.

## E. Not needed for the trial (see `checklist.md`, "before real users")

Backups and restore test, uptime monitor and alerts, error tracking, security headers, bot protection, real terms of
use and privacy policy, account deletion and export, takedown procedure, staging environment, paid hosting, penetration
test. They become mandatory when strangers can sign up or when money is involved.
- [ ] (S1-17, after S1-19) Start an edit, close the browser tab, wait: does the job finish, or does Render sleep mid-job (L54)? Read the Render log for `job_done` and the MDC jobId.
- [ ] (S1-17) Deploy while a job runs and read the shutdown lines (L55).
- [ ] (S1-18, after S1-19) Upload a 15-20 minute mp3 on production and time the convert job (L58); check the result plays and has no tags.
- [ ] (S1-18) The Docker image has `libmp3lame`: the first real job on Render must reach DONE (not `ENGINE_NOT_INSTALLED`/`EDIT_FAILED`).
- [ ] (S1-19) On production: upload, trim 2 s to 5 s, wait for DONE, download and play: about 3 s long. Then trim the result again (copy mode) and check the quality is unchanged by ear.
- [ ] (S1-19) Try to edit a clip twice at the same moment from two tabs: one must get 409.
- [ ] (S1-19) Make the second edit fail (e.g. a range past the end) and check the first result is still downloadable.
- [ ] (S1-20) Upload a corrupt file, edit it, and check the clip ends FAILED at once (no retries in the log). Then edit the same clip again after fixing nothing: it is refused or fails again with a clear code.
- [ ] (S1-20) Read the Render log of the first real failure and confirm `job_retry_scheduled` / `job_failed` lines carry the job id (L65).
- [ ] (S1-21) Start an edit on a big file, restart the Render service while it runs, and check the clip ends DONE (re-queued) and `job_runs` has rows for STUCK_JOBS_STARTUP, STUCK_JOBS, ORPHAN_SWEEP, HOUSEKEEPING.
- [ ] (S1-21) Upload and leave a clip unedited: after 24 h it is gone and its file is gone from the bucket.
- [ ] (S1-22) Open the Render log: one `request` line per call (JSON and `requestId` already confirmed on 2026-12-17); no password, token or e-mail anywhere.
- [ ] (S1-22) Open `/actuator/health/dependencies` on production: ffmpeg and storage show UP (storage shows UP even with local storage).
- [ ] (S1-23) After a deploy, open the Render log of the first boot and check the app starts from the Docker image without errors (L73).
- [ ] (S1-24) On a real song apply each operation alone and together (speed 1.25, fade 2 s in and out, volume +6 and -6, normalize). Listen: no clipping, fades smooth, pitch unchanged by speed, length as expected.
- [ ] (S1-24) Time a 5 minute song with NORMALIZE on Render (the heaviest filter) against the 300 s limit (L58).
- [ ] (S1-25) Create a test account, upload and edit a clip, delete the account with a wrong then the right password. Afterwards: login fails, the bucket has no object of that account, another account's clip still plays. Repeat with a Google-only test account (type the e-mail).
- [ ] (frontend) Open the home page on a phone: the title split, waveform and scrolling feel smooth; switch to Arabic and back; the choice survives a refresh; a deep link such as /login works after a refresh.
- [ ] (S1-28 edit screen) Upload a 3 minute mp3 and a wav, open Edit: the waveform appears; drag both trim handles and see the number fields follow; type a start after the end: the red message appears and Apply is disabled. Apply trim + speed 1.25 + fade 2 s + volume -6 + normalize: the page shows "in the queue" then "processing" then "ready"; play the result and compare its length with the line "The result will be ...". Open two browsers with two accounts and press Apply at the same time: one waits in the queue, both finish.
- [ ] (S1-29 account) Create a throw-away account, open Account: change the password (wrong current password gives an error and counts as a failed attempt; five in a row lock sign-in and the change for 15 minutes), sign in with the new password; open the site in a second browser, press "Sign out everywhere" in the first and see the second sign out within 15 minutes; then delete the throw-away account (warning, password, notice) and confirm the clips are gone from storage and sign-in fails.
- [ ] (S1-30 admin) With the admin account and two throw-away accounts: list shows both with counts and no passwords; "send password link" mail arrives and sets a new password; suspend one for 1 day (it is signed out at once and cannot sign in, the message says suspended), lift it and sign in; ban the other (sign-in says closed; registering and Google with that address are refused), then lift the ban; delete one (typed e-mail required), check its clips are gone from storage and the log shows the deletion with its e-mail; create an invite with a note, register with it, see it under "used by", revoke another and confirm sign-up with it fails; an ordinary account gets 403 from every `/admin` call.
- [ ] (Stage 2 library) Upload two songs, wait until both are Ready, tick them in the order B then A: the bar says "Selected: 2", Merge opens a dialog listing B then A. Move A up, repeat one clip, remove a row, set the overlap to 3 s and the name to your own text, press Merge: a new clip appears (queued, then ready) with that name and a length of (sum minus one overlap per join). Play it and listen to the joins: they should be smooth, with no gap and no click. The original clips are unchanged. Repeat in Arabic (names, arrows and the bar read right to left). Rename a clip, then try renaming while another is processing (no button). Try one clip shorter than twice the overlap: the dialog explains and Merge is disabled.
- [ ] (Stage 2 mix screen) Tick one or two Ready clips and press Mix. Press Play: both play together with the playhead moving. Move a level slider, press M and S while playing: you hear it at once. Stop at a moment you like and press Add on a sound (the sound must appear at that second and be heard); press the play button of three different sounds (this also proves the 37 sounds reached R2 on production). Press "Earlier 0.1 s" and "Later 0.1 s" and type a start such as 12,4. Make the mix: a new clip "Mix" appears, queued then ready; play it and compare with the preview (close but not identical; no crackle at 200 percent). Try on a phone, in Arabic, and with five long clips (the preview may switch off; the mix must still work).
- [ ] (Stage 2 mix timeline) Add a sound while stopped at some second: a tag with its name must stand at that second on the top picture with a dotted line down. Drag the tag with the mouse and with a finger: the number in its row follows, in tenths. Click the tag: its row below lights up. Drag the round handle and click the picture to move the playhead (also while playing). Drag a clip's block in its own row. Check in Arabic that the timeline still runs left to right and the text reads well.
- [ ] (Stage 2 edit screen, slice 1) Open a clip to edit. The categories (Cut and level, Tone, Sounds) show as floating text with a scarlet wave under the chosen one; the wave keeps rippling gently and glides when you pick another category; the tools fly in one after another (from the other side in Arabic). Choose Normalize, Fade and Trim in that order: three chips appear as Trim, Fade, Normalize, with the "order is fixed" line. Press a chip to edit it, ✕ to remove it. Apply once: one new result. Under Sounds, the link opens the Mix screen with this clip. Check the motion is comfortable, that it stops with reduced motion on in the system, and the layout on a phone.
- [ ] (Stage 2 edit screen, new tools) On a SHORT clip try, one at a time then together: Pitch +3 and -3 (voice higher/lower, same length); Equaliser low +8 and high -8, and the ten bands; Echo light, room, big hall; Reverse; Loop 3 (length triples). Listen to each result. Check the fade line matches what you hear. Try Loop on a clip of several minutes on production and watch that it does not fail (memory).
- [ ] (Stage 2 preview) Choose Fade and press Preview: up to 20 s from the start. Move the waveform playhead near the end and press it again: the end with the fade out. Try Volume, Equaliser, Echo, Reverse, Loop and Speed, each, then Apply and compare by ear with the saved clip. With Pitch or Normalize chosen the button is off and says why. Try a clip of 5 to 10 minutes on a phone (no freeze).
- [ ] (Stage 2 background waves) On any page the two faint waves drift slowly in opposite directions with no jump, also while scrolling and in Arabic; with "reduce motion" on in the system they stand still; on a phone the page stays smooth and the battery use is not noticeably higher.
- [ ] (Stage 2 gate, compressor, chorus) On a real voice recording with hiss try each of the three at gentle, medium and strong, preview then apply: the gate quiets the pauses without cutting word starts or ends; the compressor evens quiet and loud parts without pumping; the chorus sounds like several voices and the length is unchanged. Compare preview with result by ear. Check the Arabic names and hints.
- [ ] (Stage 2 clean noise) On production apply "Clean noise" at strong to a voice recording with wind or street noise: the job finishes, the noise is clearly lower, words are not cut, the length is the same. Try gentle and medium. Try a 10 minute clip and watch time and memory. The preview button is off and says why.
- [x] (2026-12-22, the author on production: first reminder e-mail, second reminder e-mail and removal of the test clip from the list all happened. Not checked: the bucket, the Arabic mail text, the privacy page in both languages.) (Stage 3 retention) After the deploy, check `job_runs` has a RETENTION row with OK. In the Neon SQL editor (the author) set one test clip of your own to `expires_at = now() + interval '6 days'`, restart the service, wait 4 minutes: one e-mail lists it, in your language, with a working link. Set it to 1 day: a second e-mail, and the card shows a date two days ahead. Then set `expires_at = now() - interval '1 hour'` (the second reminder column stays set), restart: the clip is gone from the list and from the bucket. Read the privacy page in both languages.
- [x] (2026-12-23, the author reported the phone test done; which of the cases below were tried was not listed.) (Upload preparation) Upload an mp3 and a phone video: each shows "in the queue" then "ready" without doing anything; play, download, mix and merge work at once; the quota shows the MP3 size; try a large video on the phone and watch how long it takes.
- [ ] (Separation; real splits into 2 and into 4 worked for the author on 2026-12-30; so did saving a part and the refusal of a clip over 5 minutes. Still to do: the sixth separation in a day, and no `sep/` objects left in R2 after deleting an account) On a phone and on a laptop: split a real song into 2 and into 4; play, mute and solo the parts; save one and find it in "my clips"; a clip over 5 minutes is refused; the sixth separation in a day is refused; delete the account afterwards and check that no `sep/` objects stay in R2.
- [ ] (Stage 5 limits; on 2026-12-30 the author saved a limit on production and it worked) In the admin page give a second account 1 clip and 0 splits: it cannot upload a second clip or split; empty the boxes and it can again; the change appears in the log. Raise your own daily splits.
- [x] (Voiceover; on 2026-12-30 on production the author heard samples, a text over 10,000 characters was refused, a long text became a clip that sounded right, and colloquial Egyptian text was spoken as Egyptian. Not checked: an account set to 0 characters.) After `GEMINI_API_KEY` is set on the host: a short Arabic text with each voice becomes a clip that plays and downloads; a text of several thousand characters is complete from first word to last, with no odd gap where the pieces join; the counter drops; set an account to 0 characters in Limits and its button stays off. "Hear a sample" reads the first words in each voice, does not lower the character counter, and hearing it again makes no new request.
- [ ] (Melody) On production: compose a few lines with everything on "AI picks", then the same lines with each maqam, speed, style and instrument changed; every result follows the choices, the notes fit the syllables, "Another melody" gives a different tune; the sixth in a day is refused; set an account to 0 melodies in Limits.
- [ ] (Karaoke) Play a new melody: four clicks, then the lit syllable matches the note you hear to the end; there is a pause after every line; the splitting reads like the way you would sing it; delete the clip and the lyrics are gone from the page.
