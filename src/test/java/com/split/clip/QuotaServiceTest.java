package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.platform.ApiException;
import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(PostgresTestConfig.class)
class QuotaServiceTest {

    private static final long MB = 1024 * 1024;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    QuotaService quota;

    @BeforeEach
    void setUp() {
        ClipTestSupport.clean(jdbc);
    }

    private void expectFull(long userId) {
        assertThatThrownBy(() -> quota.reserve(userId, "t", "f.mp3")).isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode()).isEqualTo(ClipErrorCode.QUOTA_EXCEEDED);
    }

    @Test
    void reservingCreatesAPendingClipThatHoldsTheLargestPossibleResult() {
        long user = ClipTestSupport.user(jdbc, "a@example.com", null, null);

        Clip clip = quota.reserve(user, "My song", "song.mp3");

        assertThat(clip.getId()).isNotNull();
        assertThat(clip.getState()).isEqualTo(ClipState.PENDING_UPLOAD);
        assertThat(clip.getQuotaBytes()).isEqualTo(30 * MB);
        assertThat(quota.usageOf(user)).isEqualTo(new QuotaUsage(1, 30 * MB));
    }

    @Test
    void theClipCountLimitIsEnforced() {
        ClipTestSupport.setting(jdbc, "max_bytes_per_user", String.valueOf(1000 * MB));
        long user = ClipTestSupport.user(jdbc, "b@example.com", 2, null);

        quota.reserve(user, "1", "1.mp3");
        quota.reserve(user, "2", "2.mp3");

        expectFull(user);
    }

    @Test
    void theByteLimitIsEnforcedWithThePendingReservationsCounted() {
        long user = ClipTestSupport.user(jdbc, "c@example.com", null, null);   // 100 MB default, 30 MB per reservation

        quota.reserve(user, "1", "1.mp3");
        quota.reserve(user, "2", "2.mp3");
        quota.reserve(user, "3", "3.mp3");

        expectFull(user);   // a fourth would need 120 MB
    }

    @Test
    void failedExpiredAndDeletedClipsDoNotCount() {
        long user = ClipTestSupport.user(jdbc, "d@example.com", 1, null);
        ClipTestSupport.clip(jdbc, user, "FAILED", 30 * MB);
        ClipTestSupport.clip(jdbc, user, "EXPIRED", 30 * MB);
        ClipTestSupport.clip(jdbc, user, "DELETED", 30 * MB);

        assertThat(quota.usageOf(user)).isEqualTo(new QuotaUsage(0, 0));
        quota.reserve(user, "ok", "ok.mp3");   // the one allowed clip is still free
    }

    @Test
    void everyLiveStateCounts() {
        long user = ClipTestSupport.user(jdbc, "e@example.com", 50, 10_000L * MB);
        for (String state : new String[] {"PENDING_UPLOAD", "UPLOADED", "QUEUED", "PROCESSING", "DONE"}) {
            ClipTestSupport.clip(jdbc, user, state, 1 * MB);
        }

        assertThat(quota.usageOf(user)).isEqualTo(new QuotaUsage(5, 5 * MB));
    }

    @Test
    void anAccountOverrideBeatsTheDefault() {
        long small = ClipTestSupport.user(jdbc, "small@example.com", 1, null);
        long big = ClipTestSupport.user(jdbc, "big@example.com", 50, 5000L * MB);

        quota.reserve(small, "1", "1.mp3");
        expectFull(small);
        for (int i = 0; i < 5; i++) {
            quota.reserve(big, "n" + i, "n.mp3");   // far past the 10-clip and 100 MB defaults' reach for one account
        }
        assertThat(quota.usageOf(big).clips()).isEqualTo(5);
    }

    @Test
    void anotherUsersClipsAreNotCounted() {
        long other = ClipTestSupport.user(jdbc, "other@example.com", null, null);
        long me = ClipTestSupport.user(jdbc, "me@example.com", 1, null);
        for (int i = 0; i < 3; i++) {
            ClipTestSupport.clip(jdbc, other, "UPLOADED", 30 * MB);
        }

        quota.reserve(me, "mine", "m.mp3");   // not blocked by the other account

        assertThat(quota.usageOf(me).clips()).isEqualTo(1);
    }

    @Test
    void aRefusedReservationLeavesNothingBehind() {
        long user = ClipTestSupport.user(jdbc, "f@example.com", 1, null);
        quota.reserve(user, "1", "1.mp3");

        expectFull(user);

        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void anUnknownUserIsAProgrammingError() {
        assertThatThrownBy(() -> quota.reserve(987_654L, "t", "f.mp3")).isInstanceOf(IllegalArgumentException.class);
    }
}
