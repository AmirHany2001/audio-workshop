package com.split.separation;

import com.split.clip.ClipDownloads;
import com.split.identity.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

/** Separation endpoints. The owner always comes from the token. */
@RestController
@RequestMapping("/api/v1")
class SeparationController {

    private final SeparationService separations;
    private final ClipDownloads downloads;

    SeparationController(SeparationService separations, ClipDownloads downloads) {
        this.separations = separations;
        this.downloads = downloads;
    }

    record StartRequest(@NotNull SeparationMode mode) {
    }

    record SaveRequest(String title) {
    }

    @PostMapping("/clips/{clipId}/separations")
    ResponseEntity<SeparationView> start(@AuthenticationPrincipal AuthUser user, @PathVariable UUID clipId,
            @Valid @RequestBody StartRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(separations.start(user.id(), clipId, request.mode()));
    }

    @GetMapping("/clips/{clipId}/separations")
    SeparationService.Overview overview(@AuthenticationPrincipal AuthUser user, @PathVariable UUID clipId) {
        return separations.overview(user.id(), clipId);
    }

    @GetMapping("/separations/{id}")
    SeparationView get(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id) {
        return separations.get(user.id(), id);
    }

    /** One stem as MP3, whole or one byte range, for the player. */
    @GetMapping("/separations/{id}/stems/{stem}")
    ResponseEntity<StreamingResponseBody> audio(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @PathVariable String stem, @RequestHeader(value = HttpHeaders.RANGE, required = false) String range) {
        ClipDownloads.Plan plan;
        try {
            plan = separations.planAudio(user.id(), id, stem, range);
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
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment")
                .body(out -> downloads.send(plan, out));
    }

    @PostMapping("/separations/{id}/stems/{stem}/save")
    ResponseEntity<Map<String, UUID>> save(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @PathVariable String stem, @RequestBody(required = false) SaveRequest request) {
        UUID clip = separations.save(user.id(), id, stem, request == null ? null : request.title());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("clipId", clip));
    }
}
