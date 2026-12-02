# ADR-010: MP3 as the single stored format

**Status:** Accepted
**Date:** 2026-11-22
**Deciders:** mouri2001

## Context
Users upload mp3, mp4, wav, m4a and similar files. Supporting many output formats adds code, tests and a "convert" tool. Quota needs predictable sizes. Merging and mixing need inputs with the same sample rate and channel layout. MP3 is lossy, so every encode loses a little quality.

## Decision
- Accepted uploads: MP3, MP4, WAV, M4A and similar common audio or video files, checked with magic bytes and `ffprobe` (a real audio stream must exist).
- The first step of every upload job converts the file to the standard format: MP3, 192 kbps constant bitrate, 44.1 kHz, stereo. For video the audio stream is extracted and the video is discarded.
- Every stored clip, temporary stem and download is this standard MP3. No other output format. No "convert format" tool.
- All chosen operations are applied in one FFmpeg run from the uploaded file, so each result is encoded once. Editing a saved clip again is a second generation, and the UI says the quality drops.
- Demucs input is the standard MP3. Its WAV output is converted to the standard MP3 right away. WAV is never stored.

## Options Considered

### Option A: Single standard MP3 (chosen)
| Dimension | Assessment |
|---|---|
| Complexity | Low |
| Cost | Small, predictable files (about 1.44 MB per minute) |
| Quality | Lossy, loses a little with every re-encode |

### Option B: Lossless internal format (FLAC or WAV), MP3 only on download
**Pros:** no generation loss. **Cons:** files 5 to 10 times larger, which breaks the free storage and quota plan.

### Option C: Keep the uploaded format
**Cons:** merge and mix need extra rules for mismatched formats, and quota sizes are unpredictable.

## Trade-off Analysis
Simplicity and predictable size are chosen over the last bit of quality. At 192 kbps the loss is small for the group's use.

## Consequences
- Easier: quota maths, merge and mix, testing, UI.
- Harder: the quality warning on re-edits; a 10-minute WAV upload is about 100 MB, so very long WAV files can exceed the upload limit.
- Revisit: bitrate and sample rate after listening tests; lossless internal storage if storage is no longer a constraint.

## Action Items
1. [ ] Pin the FFmpeg settings for the conversion step and test them with real files
2. [ ] Reject files with no audio stream, with a clear message
3. [ ] Show the "second generation" warning when editing a saved clip

## Update 2026-11-28 (AI stages, F6 and F9)
- The rule is one lossy encode per result, not one process. A job with an AI stage may decode the input to a temporary WAV (or float) file on the worker disk, run the model, and run the final FFmpeg step that applies the remaining operations and encodes the standard MP3 once. These intermediates are never MP3, never uploaded and are deleted at the end of the job (and at worker start). This is the carve-out from "WAV is never stored" in ADR-005: it applies to storage, not to temporary working files.
- Mode A of instrument separation (vocals plus the sum of the other stems) sums stems on decoded audio and encodes once. Summing already-encoded MP3 stems is not allowed: it adds an encode and can clip.
- Intermediate size is about 10 MB per minute for 44.1 kHz 16-bit stereo and about double for float, so cleanup length is capped (ADR-014) and separation length is capped (ADR-005).
