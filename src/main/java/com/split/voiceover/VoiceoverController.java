package com.split.voiceover;

import com.split.identity.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/voiceovers")
class VoiceoverController {

    private final VoiceoverService voiceovers;

    VoiceoverController(VoiceoverService voiceovers) {
        this.voiceovers = voiceovers;
    }

    record StartRequest(
            @NotBlank(message = "validation.required") @Size(max = 20000, message = "validation.max") String text,
            @NotNull(message = "validation.required") Voice voice) {
    }

    @PostMapping
    ResponseEntity<VoiceoverView> start(@AuthenticationPrincipal AuthUser user,
            @Valid @RequestBody StartRequest request) {
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(voiceovers.start(user.id(), request.text(), request.voice()));
    }

    /** A short sample of the text in one voice, to choose between the voices. Nothing is saved. */
    @PostMapping("/preview")
    ResponseEntity<byte[]> preview(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody StartRequest request) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/wav")).cacheControl(CacheControl.noStore())
                .body(voiceovers.preview(user.id(), request.text(), request.voice()));
    }

    @GetMapping
    VoiceoverService.Overview overview(@AuthenticationPrincipal AuthUser user) {
        return voiceovers.overview(user.id());
    }
}
