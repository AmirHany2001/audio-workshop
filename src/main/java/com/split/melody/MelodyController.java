package com.split.melody;

import com.split.identity.AuthUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/melodies")
class MelodyController {

    private final MelodyService melodies;

    MelodyController(MelodyService melodies) {
        this.melodies = melodies;
    }

    record StartRequest(
            @NotBlank(message = "validation.required") @Size(max = 5000, message = "validation.max") String lyrics,
            @NotNull(message = "validation.required") Choices.Mood mood,
            @NotNull(message = "validation.required") Choices.Speed speed,
            @NotNull(message = "validation.required") Choices.Style style,
            @NotNull(message = "validation.required") Choices.Instrument instrument,
            @NotNull(message = "validation.required") Choices.Maqam maqam) {
    }

    @PostMapping
    ResponseEntity<MelodyView> start(@AuthenticationPrincipal AuthUser user, @Valid @RequestBody StartRequest request) {
        Choices choices = new Choices(request.mood(), request.speed(), request.style(), request.instrument(),
                request.maqam());
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .body(melodies.start(user.id(), request.lyrics(), choices));
    }

    @GetMapping
    MelodyService.Overview overview(@AuthenticationPrincipal AuthUser user) {
        return melodies.overview(user.id());
    }
}
