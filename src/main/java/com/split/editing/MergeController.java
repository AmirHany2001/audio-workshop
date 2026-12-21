package com.split.editing;

import com.split.clip.ClipQueries;
import com.split.clip.ClipResponse;
import com.split.identity.AuthUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Joins saved clips into a NEW clip. The inputs are never changed. */
@RestController
@RequestMapping("/api/v1/clips")
class MergeController {

    private final MergeService merges;
    private final ClipQueries clips;

    MergeController(MergeService merges, ClipQueries clips) {
        this.merges = merges;
        this.clips = clips;
    }

    /** 202 Accepted: the new clip is QUEUED. The client asks GET /clips/{id} until it is DONE or FAILED. */
    @PostMapping("/merge")
    ResponseEntity<ClipResponse> merge(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody MergeRequest request) {
        UUID id = merges.enqueue(user.id(), request.clipIds(), request.crossfadeMs());
        return ResponseEntity.accepted().body(clips.get(user.id(), id));
    }
}
