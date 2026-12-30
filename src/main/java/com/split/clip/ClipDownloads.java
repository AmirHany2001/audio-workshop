package com.split.clip;

import com.split.platform.ApiException;
import com.split.storage.StorageNotFoundException;
import com.split.storage.StorageService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpRange;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Serves the finished MP3. The clip is read in a short transaction that ends BEFORE any byte is sent, so a slow
 * download never holds a database connection. Bytes go from storage to the response through a fixed buffer.
 */
@Service
public class ClipDownloads {

    private static final Logger log = LoggerFactory.getLogger(ClipDownloads.class);

    private final ClipRepository clips;
    private final StorageService storage;

    ClipDownloads(ClipRepository clips, StorageService storage) {
        this.clips = clips;
        this.storage = storage;
    }

    /** What to send: the whole file, or one byte range of it. */
    public record Plan(String title, String key, long start, long length, long total, boolean partial) {
    }

    /** The reading step: ownership, state and the range decision. No storage access here. */
    @Transactional(readOnly = true)
    Plan plan(Long userId, UUID id, String rangeHeader) {
        Clip clip = clips.findOwned(id, userId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        if (clip.getState() != ClipState.DONE || clip.getOutputKey() == null) {
            throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
        }
        Long size = clip.getOutputSizeBytes();
        if (size == null) {
            throw new IllegalStateException("A DONE clip has no output size: clip " + id);
        }
        return choose(clip.getTitle(), clip.getOutputKey(), size, rangeHeader);
    }

    /**
     * The file a clip waits with before its first edit, so the edit screen can draw and play it. Only the owner, only
     * while the clip is UPLOADED: once an edit has run, the result is the current audio and /download serves it.
     */
    @Transactional(readOnly = true)
    SourcePlan planSource(Long userId, UUID id, String rangeHeader) {
        Clip clip = clips.findOwned(id, userId).orElseThrow(() -> new ApiException(ClipErrorCode.CLIP_NOT_FOUND));
        if (clip.getState() != ClipState.UPLOADED || clip.getSourceKey() == null || clip.getSourceSizeBytes() == null) {
            throw new ApiException(ClipErrorCode.CLIP_NOT_READY);
        }
        return new SourcePlan(choose(clip.getTitle(), clip.getSourceKey(), clip.getSourceSizeBytes(), rangeHeader),
                sourceContentType(clip.getOriginalFilename()));
    }

    /** A plan plus the audio type to answer with. */
    record SourcePlan(Plan plan, String contentType) {
    }

    /** The audio type from the name the file was uploaded with; the content is checked at upload, this is only a hint. */
    static String sourceContentType(String originalFilename) {
        String name = originalFilename == null ? "" : originalFilename.toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".wav")) {
            return "audio/wav";
        }
        if (name.endsWith(".mp4") || name.endsWith(".m4a")) {
            return "audio/mp4";
        }
        return "audio/mpeg";
    }

    /**
     * One range is honoured (206). No range, a header we cannot read, or several ranges all mean "send everything"
     * (200), which the HTTP rules allow. A range that starts past the end is a 416.
     */
    public static Plan choose(String title, String key, long total, String rangeHeader) {
        if (rangeHeader == null || total == 0) {
            return new Plan(title, key, 0, total, total, false);
        }
        List<HttpRange> ranges;
        try {
            ranges = HttpRange.parseRanges(rangeHeader);
        } catch (IllegalArgumentException e) {
            return new Plan(title, key, 0, total, total, false);
        }
        if (ranges.size() != 1) {
            return new Plan(title, key, 0, total, total, false);
        }
        HttpRange range = ranges.get(0);
        long start = range.getRangeStart(total);
        long end = range.getRangeEnd(total);
        if (start >= total || start > end) {
            throw new RangeNotSatisfiableException(total);
        }
        return new Plan(title, key, start, end - start + 1, total, true);
    }

    /**
     * Copies the planned bytes to the response. A client that closes the connection (a seek, a closed tab) is normal:
     * the copy simply stops. A storage problem is a real error and is thrown.
     */
    public void send(Plan plan, OutputStream out) throws IOException {
        try (InputStream in = plan.partial() ? storage.openRange(plan.key(), plan.start(), plan.length())
                : storage.open(plan.key())) {
            byte[] buffer = new byte[64 * 1024];
            long left = plan.length();
            int n;
            while (left > 0 && (n = in.read(buffer, 0, (int) Math.min(buffer.length, left))) >= 0) {
                try {
                    out.write(buffer, 0, n);
                } catch (IOException clientGone) {
                    log.debug("Client stopped the download of {}", plan.key());
                    return;
                }
                left -= n;
            }
        } catch (StorageNotFoundException e) {
            log.error("Clip file {} is missing from storage although its clip is DONE", plan.key());
            throw e;
        }
    }

    /** The range starts after the end of the file: the answer is 416 with the real size. */
    public static final class RangeNotSatisfiableException extends RuntimeException {
        private final long total;

        RangeNotSatisfiableException(long total) {
            super("range not satisfiable", null, false, false);
            this.total = total;
        }

        public long total() {
            return total;
        }
    }
}
