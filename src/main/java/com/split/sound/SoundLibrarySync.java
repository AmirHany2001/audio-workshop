package com.split.sound;

import com.split.storage.StorageService;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Brings the library shipped inside the jar (classpath sounds/, built by sound-library/build.py) into the database
 * and the storage when the application starts. It can run any number of times: a sound whose row and file are
 * already there is only refreshed. A problem with one sound is logged and that sound stays hidden; it never stops
 * the application from starting. Nothing here comes from a user.
 */
@Component
class SoundLibrarySync implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SoundLibrarySync.class);

    /** One line of sounds/catalog.json. */
    record Entry(String slug, String nameEn, String nameAr, String category, String licence, String credit,
            String sourceUrl, int durationMs, long sizeBytes) {
    }

    private final JdbcClient jdbc;
    private final StorageService storage;
    private final boolean enabled;

    SoundLibrarySync(JdbcClient jdbc, StorageService storage, @Value("${app.sounds.sync-on-start:true}") boolean enabled) {
        this.jdbc = jdbc;
        this.storage = storage;
        this.enabled = enabled;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (enabled) {
            sync();
        }
    }

    void sync() {
        List<Entry> entries;
        try (InputStream in = new ClassPathResource("sounds/catalog.json").getInputStream()) {
            entries = JsonMapper.builder().build().readValue(in, new tools.jackson.core.type.TypeReference<List<Entry>>() { });
        } catch (Exception e) {
            log.warn("sound_library_catalog_unreadable error={}", e.toString());
            return;
        }
        int ready = 0;
        for (Entry entry : entries) {
            try {
                syncOne(entry);
                ready++;
            } catch (Exception e) {
                log.warn("sound_library_entry_failed slug={} error={}", entry.slug(), e.toString());
                jdbc.sql("UPDATE sound_effects SET active = FALSE WHERE slug = :s").param("s", entry.slug()).update();
            }
        }
        log.info("sound_library_synced ready={} total={}", ready, entries.size());
    }

    private void syncOne(Entry e) throws Exception {
        String key = "sfx/" + e.slug() + ".mp3";
        if (!storage.exists(key)) {
            Path temp = Files.createTempFile("sound-", ".mp3");
            try (InputStream in = new ClassPathResource("sounds/" + e.slug() + ".mp3").getInputStream()) {
                Files.copy(in, temp, StandardCopyOption.REPLACE_EXISTING);
                storage.put(key, temp, "audio/mpeg");
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        jdbc.sql("""
                INSERT INTO sound_effects (slug, name_en, name_ar, category, duration_ms, size_bytes, object_key, licence,
                                           credit, source_url, active)
                VALUES (:slug, :en, :ar, :cat, :dur, :size, :key, :lic, :credit, :url, TRUE)
                ON CONFLICT (slug) DO UPDATE SET name_en = :en, name_ar = :ar, category = :cat, duration_ms = :dur,
                    size_bytes = :size, object_key = :key, licence = :lic, credit = :credit, source_url = :url, active = TRUE
                """).param("slug", e.slug()).param("en", e.nameEn()).param("ar", e.nameAr()).param("cat", e.category())
                .param("dur", e.durationMs()).param("size", e.sizeBytes()).param("key", key).param("lic", e.licence())
                .param("credit", e.credit()).param("url", e.sourceUrl()).update();
    }
}
