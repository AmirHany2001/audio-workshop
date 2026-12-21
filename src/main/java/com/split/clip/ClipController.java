package com.split.clip;

import com.split.identity.AuthUser;
import com.split.platform.ApiException;
import com.split.platform.ApiMessage;
import com.split.platform.ApiMessages;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Upload, list and detail. Every method works for the signed-in user only; the id of the owner always comes from the
 * token (never from the request), so there is no way to name someone else's account.
 */
@RestController
@RequestMapping("/api/v1/clips")
class ClipController {

    /** Room for the multipart envelope (boundaries, headers) on top of the file itself. */
    private static final long ENVELOPE_ALLOWANCE = 1024 * 1024;

    private final UploadService uploads;
    private final ClipQueries queries;
    private final ClipDownloads downloads;
    private final ClipDeleter deleter;
    private final ClipRenamer renamer;
    private final ApiMessages messages;

    ClipController(UploadService uploads, ClipQueries queries, ClipDownloads downloads, ClipDeleter deleter,
            ClipRenamer renamer, ApiMessages messages) {
        this.uploads = uploads;
        this.queries = queries;
        this.downloads = downloads;
        this.deleter = deleter;
        this.renamer = renamer;
        this.messages = messages;
    }

    /**
     * The request is multipart and parsed lazily: nothing of the body is read until the service asks for the file,
     * and it does that after reserving the quota. The pre-check here needs only headers.
     */
    @PostMapping("/uploads")
    ResponseEntity<ClipResponse> upload(@AuthenticationPrincipal AuthUser user, HttpServletRequest request) {
        long length = request.getContentLengthLong();
        if (length < 0) {
            throw new ApiException(ClipErrorCode.UPLOAD_LENGTH_REQUIRED);
        }
        if (length > uploads.maxUploadBytes() + ENVELOPE_ALLOWANCE) {
            throw new ApiException(ClipErrorCode.UPLOAD_TOO_LARGE);
        }
        UUID id = uploads.upload(user.id(), () -> filePart(request));
        return ResponseEntity.created(URI.create("/api/v1/clips/" + id)).body(queries.get(user.id(), id));
    }

    /** Opens the "file" part (this is what reads the body). Wrong shape or a too-large body become clean errors. */
    private static IncomingFile filePart(HttpServletRequest request) {
        Part part;
        try {
            part = request.getPart("file");
        } catch (IOException | jakarta.servlet.ServletException | IllegalStateException e) {
            if (isSizeLimit(e)) {
                throw new ApiException(ClipErrorCode.UPLOAD_TOO_LARGE);
            }
            throw new ApiException(ClipErrorCode.UPLOAD_MISSING_FILE);
        }
        if (part == null || part.getSubmittedFileName() == null) {
            throw new ApiException(ClipErrorCode.UPLOAD_MISSING_FILE);
        }
        return new IncomingFile() {
            @Override
            public String filename() {
                return part.getSubmittedFileName();
            }

            @Override
            public InputStream stream() throws IOException {
                return part.getInputStream();
            }

            @Override
            public void close() {
                try {
                    part.delete();   // the container's temp copy of the upload
                } catch (IOException | UnsupportedOperationException e) {
                    // the container removes it at the end of the request anyway (a mock part cannot delete)
                }
            }
        };
    }

    private static boolean isSizeLimit(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t.getClass().getSimpleName().contains("SizeLimitExceeded")) {
                return true;
            }
        }
        return false;
    }

    @GetMapping
    ClipListResponse list(@AuthenticationPrincipal AuthUser user) {
        return queries.list(user.id());
    }

    /** Renames a clip. Allowed in every state except while an upload or a job is working on it (409). */
    @PatchMapping("/{id}")
    ClipResponse rename(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @jakarta.validation.Valid @RequestBody RenameRequest request) {
        renamer.rename(user.id(), id, request.title());
        return queries.get(user.id(), id);
    }

    @GetMapping("/{id}")
    ClipResponse get(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        return queries.get(user.id(), id);
    }

    /**
     * The finished MP3, whole or one byte range (206) so a player can seek. Only the owner, only when DONE.
     * Always "attachment": the page fetches the bytes with its token and plays them from a blob.
     */
    @GetMapping("/{id}/download")
    ResponseEntity<StreamingResponseBody> download(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        ClipDownloads.Plan plan;
        try {
            plan = downloads.plan(user.id(), id, range);
        } catch (ClipDownloads.RangeNotSatisfiableException e) {
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + e.total()).build();
        }
        ResponseEntity.BodyBuilder response = ResponseEntity.status(plan.partial() ? HttpStatus.PARTIAL_CONTENT
                : HttpStatus.OK);
        if (plan.partial()) {
            response.header(HttpHeaders.CONTENT_RANGE, "bytes " + plan.start() + "-"
                    + (plan.start() + plan.length() - 1) + "/" + plan.total());
        }
        return response.contentType(MediaType.parseMediaType("audio/mpeg"))
                .contentLength(plan.length())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(plan.title() + ".mp3", StandardCharsets.UTF_8).build().toString())
                .body(out -> downloads.send(plan, out));
    }

    /** The uploaded file of a clip that has not been edited yet, for the edit screen's waveform and preview. */
    @GetMapping("/{id}/source")
    ResponseEntity<StreamingResponseBody> source(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        ClipDownloads.SourcePlan source;
        try {
            source = downloads.planSource(user.id(), id, range);
        } catch (ClipDownloads.RangeNotSatisfiableException e) {
            return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                    .header(HttpHeaders.CONTENT_RANGE, "bytes */" + e.total()).build();
        }
        ClipDownloads.Plan plan = source.plan();
        ResponseEntity.BodyBuilder response = ResponseEntity.status(plan.partial() ? HttpStatus.PARTIAL_CONTENT
                : HttpStatus.OK);
        if (plan.partial()) {
            response.header(HttpHeaders.CONTENT_RANGE, "bytes " + plan.start() + "-"
                    + (plan.start() + plan.length() - 1) + "/" + plan.total());
        }
        return response.contentType(MediaType.parseMediaType(source.contentType()))
                .contentLength(plan.length())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .body(out -> downloads.send(plan, out));
    }

    /** Deletes the clip and its files and frees its quota. The answer carries a message in the request language. */
    @DeleteMapping("/{id}")
    ApiMessage delete(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        deleter.delete(user.id(), id);
        return messages.of("CLIP_DELETED", "message.clipDeleted");
    }
}
