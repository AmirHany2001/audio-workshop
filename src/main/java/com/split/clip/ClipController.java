package com.split.clip;

import com.split.identity.AuthUser;
import com.split.platform.ApiException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.Part;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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

    ClipController(UploadService uploads, ClipQueries queries) {
        this.uploads = uploads;
        this.queries = queries;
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

    @GetMapping("/{id}")
    ClipResponse get(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        return queries.get(user.id(), id);
    }
}
