package com.split.sound;

import com.split.platform.ApiException;
import com.split.storage.StorageService;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

/**
 * The ready-made sounds offered to every signed-in user. They belong to nobody, so there is no owner check: only
 * sounds that are active are visible, and an inactive or unknown one is a plain 404.
 */
@Service
public class SoundCatalog {

    /** What a screen needs: the name already in the user's language. */
    public record SoundView(UUID id, String slug, String name, String category, int durationMs) {
    }

    /** What the mix needs: the length to plan the result, and the English name for the title of the new clip. */
    public record ActiveSound(UUID id, String nameEn, int durationMs, String objectKey) {
    }

    private final JdbcClient jdbc;
    private final StorageService storage;

    SoundCatalog(JdbcClient jdbc, StorageService storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    /** Active sounds, by category then name, named in Arabic when the language is Arabic and in English otherwise. */
    public List<SoundView> list(Locale locale) {
        boolean arabic = locale != null && "ar".equals(locale.getLanguage());
        return jdbc.sql("""
                SELECT id, slug, CASE WHEN :ar THEN name_ar ELSE name_en END AS name, category, duration_ms
                FROM sound_effects WHERE active ORDER BY category, name_en
                """).param("ar", arabic)
                .query((rs, i) -> new SoundView(rs.getObject("id", UUID.class), rs.getString("slug"), rs.getString("name"),
                        rs.getString("category"), rs.getInt("duration_ms")))
                .list();
    }

    public Optional<ActiveSound> activeById(UUID id) {
        return jdbc.sql("SELECT id, name_en, duration_ms, object_key FROM sound_effects WHERE id = :id AND active")
                .param("id", id)
                .query((rs, i) -> new ActiveSound(rs.getObject("id", UUID.class), rs.getString("name_en"),
                        rs.getInt("duration_ms"), rs.getString("object_key")))
                .optional();
    }

    /** The MP3 of an active sound (small: a few tens of kilobytes). */
    public byte[] audio(UUID id) {
        ActiveSound sound = activeById(id).orElseThrow(() -> new ApiException(SoundErrorCode.SOUND_NOT_FOUND));
        try (InputStream in = storage.open(sound.objectKey())) {
            return in.readAllBytes();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the sound " + sound.id(), e);
        }
    }
}
