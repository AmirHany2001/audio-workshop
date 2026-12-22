# Licences of everything we plan to use

Written 2026-11-28 for the private, non-commercial scope (ADR-015). This is not legal advice.
Confidence column: **Searched** = checked on the web on 2026-11-28; **Memory** = from memory, must be checked when the version is pinned (VERIFY).
"Private use" = the author and friends, free, no sharing. "If it ever goes public or paid" = what to recheck first.

## Verdict for the current scope
Nothing needs to be bought or requested. Everything below is free to use privately. Two items carry a caveat that matters only if the scope changes: the Demucs weights and the LarsNet weights.

## AI and audio models

| Component | Licence | Private use | If it ever goes public or paid | Confidence |
| --- | --- | --- | --- | --- |
| Demucs code | MIT | Fine | Fine | Searched |
| Demucs pretrained weights (htdemucs, ft, 6s) | Unresolved. Cards say MIT; a discussion on the original repo says research-only; trained on MUSDB18-HQ (educational use only) plus other material | Low risk, scope decision | **Recheck first**; may need another model or permission | Searched |
| MUSDB18 (training data of Demucs) | Educational use only; commercial use needs rights holders' permission | Not used by us directly | Relevant to the weights question | Searched |
| LarsNet (drum split, optional, not committed) | Code reported MIT; weights CC BY-NC 4.0 | Fine (non-commercial) | Not allowed commercially | Searched |
| DrumSep community weights | No documented licence | Avoid | Avoid | Searched |
| Community strings, winds and guitar checkpoints (ZFTurbo thread) | No licence stated; unknown authors; unsafe to load | Not used | Not used | Searched |
| RNNoise (FFmpeg `arnndn`) and the model `speech-denoise.rnnn` (`bd.rnnn`, "beguiling drafter", from github.com/GregorR/rnnoise-models, downloaded 2026-12-22, kept in `src/main/resources/models/`) | BSD-style (code); the models repository says the models are not subject to copyright | Fine | Fine on that statement; keep this source note | Searched |
| DeepFilterNet (candidate, noise) | Reported MIT or Apache-2.0 (dual); weights licence to check | Fine | Check weights | Memory |
| PyTorch | BSD-3-Clause | Fine | Fine | Memory |
| Resemble Enhance, noisereduce | Not chosen | n/a | n/a | n/a |

## Media tools

| Component | Licence | Private use | If it ever goes public or paid | Confidence |
| --- | --- | --- | --- | --- |
| FFmpeg | LGPL 2.1 or later by default; GPL if built with GPL options (many Linux packages are) | Fine: we run it as a separate program on our server and do not distribute it | Still fine for a hosted service; distributing the image publicly would bring GPL duties if the build is GPL | Memory |
| LAME (MP3 encoder, `libmp3lame`) | LGPL | Fine | Fine; MP3 patents have expired | Memory |

## Backend and frontend software

| Component | Licence | Confidence |
| --- | --- | --- |
| Spring Boot, Spring Framework, Spring Security, Spring Data | Apache 2.0 | Memory |
| Hibernate ORM | LGPL 2.1 for older versions, Apache 2.0 for newer ones; check the pinned version | Memory |
| PostgreSQL | PostgreSQL Licence (permissive) | Memory |
| PostgreSQL JDBC driver | BSD-2-Clause | Memory |
| Flyway Community | Apache 2.0 | Memory |
| JWT libraries (Nimbus, JJWT) | Apache 2.0 | Memory |
| React, Vite, react-i18next, i18next | MIT | Memory |
| Testcontainers | MIT | Memory |
| Mailpit (dev) | MIT | Memory |
| MinIO (dev only) | AGPL-3.0; we run it locally and never expose or ship it | Memory |
| Docker Engine and Compose | Apache 2.0; Docker Desktop terms differ for large companies, free for personal use | Memory |

## Services (terms of service, free tiers)

| Service | Use | Note | Confidence |
| --- | --- | --- | --- |
| Cloudflare R2 | Audio storage | Free tier 10 GB-month, free egress | Searched |
| Neon | PostgreSQL | Free plan 1 GB per project | Searched |
| Render | Backend host | Free service sleeps after 15 minutes, ephemeral disk | Searched |
| Vercel | Frontend host | Check free-plan limits and terms | Memory |
| Google Cloud (OAuth sign-in) | Login with Google | Free; accept the terms; client id and secret go in environment variables | Memory |
| Brevo or Resend | Transactional email | Free tier limits and sender setup to verify | Memory |
| Hugging Face Spaces, Oracle Always Free | Possible worker hosts | Free limits and rules to verify; may not allow what we need | Searched / Memory |

## Ready-made sounds (the MIX sound library, Stage 2)
Source: Kenney (kenney.nl). Both packs say "License (Creative Commons Zero, CC0)" in their own `License.txt`, which is kept next to the files in `sound-library/source/`: commercial use allowed, credit not required (the catalog still stores the credit). Checked on the pack pages on 2026-12-21.

| Pack | Page | Licence | Files used |
| --- | --- | --- | --- |
| RPG Audio (50 files) | https://kenney.nl/assets/rpg-audio | CC0 1.0 | 17 (doors, book, coins, cloth, knife, latch, pot, chop, creak) |
| Impact Sounds (130 files) | https://kenney.nl/assets/impact-sounds | CC0 1.0 | 20 (footsteps, hits, metal, glass, bell, plank, pickaxe) |

The list of the 37 sounds, with names in English and Arabic, is `sound-library/catalog.json`. `python sound-library/build.py` turns them into standard MP3s (peak at -3 dB) inside `src/main/resources/sounds/`. A new pack needs its licence checked and added to this table first; never CC-BY-NC, never "free but do not redistribute".
Note: these packs have no clapping; real claps need a CC0 sound from Freesound (check the licence on each file's own page).

## Music copyright
The audio users upload is not covered by any licence above. The user is responsible for having the right to use it (ADR-001). The tool stores clips privately for 30 days and offers no sharing.

## To do
1. Verify every Memory row when versions are pinned.
2. Commit `THIRD_PARTY_NOTICES.md` when code exists.
3. Before any change of scope, start with ADR-015.
