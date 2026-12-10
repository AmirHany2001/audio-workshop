package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.orm.ObjectOptimisticLockingFailureException;

@SpringBootTest
@Import(PostgresTestConfig.class)
class ClipVersionTest {

    @Autowired
    JdbcClient jdbc;
    @Autowired
    QuotaService quota;
    @Autowired
    ClipRepository clips;

    @BeforeEach
    void setUp() {
        ClipTestSupport.clean(jdbc);
    }

    @Test
    void theSecondOfTwoWritersOfOneClipIsRefusedInsteadOfOverwritingTheFirst() {
        long user = ClipTestSupport.user(jdbc, "v@example.com", null, null);
        var id = quota.reserve(user, "t", "f.mp3").getId();

        // Two requests read the same clip (outside a transaction they are separate, detached copies).
        Clip first = clips.findById(id).orElseThrow();
        Clip second = clips.findById(id).orElseThrow();
        first.setState(ClipState.UPLOADED);
        second.setState(ClipState.FAILED);

        clips.save(first);
        assertThatThrownBy(() -> clips.save(second)).isInstanceOf(ObjectOptimisticLockingFailureException.class);

        Clip stored = clips.findById(id).orElseThrow();
        assertThat(stored.getState()).isEqualTo(ClipState.UPLOADED);
        assertThat(stored.getVersion()).isEqualTo(1);
    }

    @Test
    void theIdIsMadeInJavaBeforeTheInsert() {
        long user = ClipTestSupport.user(jdbc, "id@example.com", null, null);

        assertThat(quota.reserve(user, "t", "f.mp3").getId()).isNotNull();
    }
}
