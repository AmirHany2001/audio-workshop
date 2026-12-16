package com.split.clip;

import com.split.media.MediaInfo;
import com.split.media.MediaProbe;
import com.split.media.MediaProbeException;
import com.split.platform.ApiException;
import com.split.storage.StorageService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Takes one uploaded file from "bytes on the wire" to "an UPLOADED clip": reserve room, copy to a work file,
 * check it, store it, record it. Any failure after the reservation gives the room back and removes what was written.
 * No database transaction is open while the file is copied, probed or stored.
 */
@Service
class UploadService {

    private static final Logger log = LoggerFactory.getLogger(UploadService.class);

    /** What a finished MP3 costs per second at the standard 192 kbps (ADR-010), plus room for headers and rounding. */
    private static final long OUTPUT_BYTES_PER_SECOND = 192_000 / 8;
    private static final long OUTPUT_HEADROOM_BYTES = 256 * 1024;

    private final QuotaService quota;
    private final ClipWriter writer;
    private final LimitsService limits;
    private final MediaProbe probe;
    private final StorageService storage;
    private final Path workDir;

    UploadService(QuotaService quota, ClipWriter writer, LimitsService limits, MediaProbe probe,
            StorageService storage, @Value("${app.upload.work-dir}") Path workDir) {
        this.quota = quota;
        this.writer = writer;
        this.limits = limits;
        this.probe = probe;
        this.storage = storage;
        this.workDir = workDir;
    }

    /** The largest upload in bytes (app_settings, cached for a few seconds). */
    long maxUploadBytes() {
        return limits.defaults().maxUploadBytes();
    }

    /**
     * @param in the file's bytes; read once, never held in memory
     * @return the new clip's id (state UPLOADED)
     */
    UUID upload(Long userId, IncomingFileSource source) {
        // 1. Reserve room (short transaction). Fails with QUOTA_EXCEEDED before the body is read. The file name is
        //    not known yet (it is inside the body), so the clip gets placeholder names that step 7 replaces.
        Clip clip = quota.reserve(userId, "Untitled", "upload");
        UUID id = clip.getId();
        Path work = workDir.resolve(id.toString());
        String key = null;
        try (IncomingFile file = source.open()) {
            // 2. Only now is the body read. The name decides the allowed kind.
            String originalFilename = file.filename();
            UploadRules.Kind kind = UploadRules.kindOf(originalFilename);
            Files.createDirectories(workDir);
            long size;
            try (InputStream in = file.stream()) {
                size = copyBounded(in, work, maxUploadBytes());
            }
            UploadRules.requireMagicBytes(work, kind);
            MediaInfo info = probeOrReject(work);
            if (!info.hasAudio()) {
                throw new ApiException(ClipErrorCode.UPLOAD_NO_AUDIO);
            }
            if (info.durationMs() <= 0) {
                throw new ApiException(ClipErrorCode.UPLOAD_TYPE_UNSUPPORTED);
            }
            if (info.durationMs() > limits.defaults().maxUploadSeconds() * 1000) {
                throw new ApiException(ClipErrorCode.UPLOAD_TOO_LONG);
            }
            key = "src/" + id;
            storage.put(key, work, contentTypeOf(kind));
            writer.markUploaded(id, UploadRules.title(originalFilename),
                    UploadRules.displayFilename(originalFilename), key, size, (int) info.durationMs(),
                    shrunkReservation(info.durationMs(), clip.getQuotaBytes()));
            return id;
        } catch (IOException e) {
            giveBack(id, key);
            throw new java.io.UncheckedIOException(e);
        } catch (RuntimeException e) {
            giveBack(id, key);
            throw e;
        } finally {
            deleteQuietly(work);   // always, success or failure
        }
    }

    private MediaInfo probeOrReject(Path file) {
        try {
            return probe.probe(file);
        } catch (MediaProbeException e) {
            if (e.isNotInstalled()) {
                throw e;   // our fault: a plain 500, not "your file is bad"
            }
            throw new ApiException(ClipErrorCode.UPLOAD_TYPE_UNSUPPORTED);
        }
    }

    /** What the finished MP3 can need, never above the per-result maximum that was reserved at the start. */
    static long shrunkReservation(long durationMs, long reserved) {
        long estimate = (durationMs * OUTPUT_BYTES_PER_SECOND + 999) / 1000 + OUTPUT_HEADROOM_BYTES;
        return Math.min(estimate, reserved);
    }

    /** Copies with a fixed buffer and stops at the limit, so a huge or endless body cannot fill the disk. */
    private static long copyBounded(InputStream in, Path target, long limit) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        try (OutputStream out = Files.newOutputStream(target)) {
            int n;
            while ((n = in.read(buffer)) >= 0) {
                total += n;
                if (total > limit) {
                    throw new ApiException(ClipErrorCode.UPLOAD_TOO_LARGE);
                }
                out.write(buffer, 0, n);
            }
        }
        return total;
    }

    private static String contentTypeOf(UploadRules.Kind kind) {
        return switch (kind) {
            case MP3 -> "audio/mpeg";
            case WAV -> "audio/wav";
            case MP4 -> "audio/mp4";
        };
    }

    /** Frees the reservation and removes a stored object. Best effort: a failure here is only logged. */
    private void giveBack(UUID id, String key) {
        try {
            writer.abandon(id);
        } catch (RuntimeException e) {
            log.error("Could not release the reservation of clip {}: the orphan sweep must clean it", id, e);
        }
        if (key != null) {
            try {
                storage.delete(key);
            } catch (RuntimeException e) {
                log.error("Could not remove object {} of an upload that failed", key, e);
            }
        }
    }

    private static void deleteQuietly(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.warn("Could not delete the work file {}", file.getFileName());
        }
    }
}
