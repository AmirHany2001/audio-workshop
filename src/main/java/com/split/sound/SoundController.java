package com.split.sound;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The sound library: the list, and each sound's audio for a preview in the browser. Signed-in users only. */
@RestController
@RequestMapping("/api/v1/sounds")
class SoundController {

    private final SoundCatalog sounds;

    SoundController(SoundCatalog sounds) {
        this.sounds = sounds;
    }

    @GetMapping
    List<SoundCatalog.SoundView> list() {
        return sounds.list(LocaleContextHolder.getLocale());
    }

    @GetMapping("/{id}/audio")
    ResponseEntity<byte[]> audio(@PathVariable UUID id) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("audio/mpeg"))
                .cacheControl(CacheControl.maxAge(1, TimeUnit.DAYS).cachePrivate())
                .body(sounds.audio(id));
    }
}
