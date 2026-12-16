package com.split.editing;

import com.split.clip.ClipQueries;
import com.split.clip.ClipResponse;
import com.split.identity.AuthUser;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Starts an edit. The owner is always the signed-in user, never something in the request. */
@RestController
@RequestMapping("/api/v1/clips")
class EditController {

    private final JobQueue queue;
    private final ClipQueries clips;

    EditController(JobQueue queue, ClipQueries clips) {
        this.queue = queue;
        this.clips = clips;
    }

    /**
     * 202 Accepted: the work is queued, not done. The client asks GET /clips/{id} until the state is DONE or FAILED.
     * An empty "ops" list means "only convert".
     */
    @PostMapping("/{id}/edits")
    ResponseEntity<ClipResponse> edit(@AuthenticationPrincipal AuthUser user, @PathVariable UUID id,
            @Valid @RequestBody EditRequest request) {
        queue.enqueue(user.id(), id, request.ops());
        return ResponseEntity.accepted().body(clips.get(user.id(), id));
    }
}
