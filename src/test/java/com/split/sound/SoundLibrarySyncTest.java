package com.split.sound;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The library shipped in the jar reaches the database and the storage, and doing it twice changes nothing. */
@SpringBootTest
@Import(PostgresTestConfig.class)
class SoundLibrarySyncTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    SoundLibrarySync sync;
    @Autowired
    StorageService storage;

    @Test
    void everySoundHasARowAFileAndACc0Licence() {
        sync.sync();

        assertThat(jdbc.sql("SELECT count(*) FROM sound_effects WHERE active").query(Long.class).single()).isEqualTo(37);
        assertThat(jdbc.sql("SELECT count(*) FROM sound_effects WHERE licence <> 'CC0 1.0' OR credit = '' OR source_url NOT LIKE 'https://kenney.nl/%'")
                .query(Long.class).single()).isZero();
        jdbc.sql("SELECT object_key FROM sound_effects").query(String.class).list()
                .forEach(key -> assertThat(storage.exists(key)).as(key).isTrue());
        assertThat(jdbc.sql("SELECT count(*) FROM sound_effects WHERE name_ar = '' OR name_en = '' OR duration_ms > 3000")
                .query(Long.class).single()).isZero();
    }

    @Test
    void runningItTwiceKeepsTheSameRowsAndRestoresAHiddenSound() {
        sync.sync();
        var ids = jdbc.sql("SELECT id FROM sound_effects ORDER BY slug").query(String.class).list();
        jdbc.sql("UPDATE sound_effects SET active = FALSE, name_en = 'changed' WHERE slug = 'bell'").update();

        sync.sync();

        assertThat(jdbc.sql("SELECT id FROM sound_effects ORDER BY slug").query(String.class).list()).isEqualTo(ids);
        assertThat(jdbc.sql("SELECT name_en || active FROM sound_effects WHERE slug = 'bell'").query(String.class).single())
                .isEqualTo("Belltrue");
    }
}
