package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.platform.ApiException;
import com.split.support.PostgresTestConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The race that the user-row lock exists for: many reservations of ONE user at the same instant, with room for only
 * three. Without the lock several would count "0 used" together and all succeed. NOT @Transactional on purpose: each
 * thread needs its own real transaction that really commits, so the test cleans up after itself.
 * It repeats 20 times, because a race that passes once proves little.
 */
@SpringBootTest
@Import(PostgresTestConfig.class)
class QuotaRaceTest {

    private static final int THREADS = 8;
    private static final int ROOM = 3;

    @Autowired
    JdbcClient jdbc;
    @Autowired
    QuotaService quota;

    @BeforeEach
    void setUp() {
        ClipTestSupport.clean(jdbc);
    }

    @RepeatedTest(20)
    void exactlyTheRoomAvailableSucceeds() throws Exception {
        ClipTestSupport.setting(jdbc, "max_bytes_per_user", String.valueOf(10_000L * 1024 * 1024));
        long user = ClipTestSupport.user(jdbc, "race" + System.nanoTime() + "@example.com", ROOM, null);

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        AtomicInteger refused = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < THREADS; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();   // everybody starts together
                    try {
                        quota.reserve(user, "t", "f.mp3");
                        succeeded.incrementAndGet();
                    } catch (ApiException e) {
                        refused.incrementAndGet();
                    }
                    return null;
                }));
            }
            ready.await();
            go.countDown();
            for (Future<?> future : futures) {
                future.get();   // rethrows anything unexpected
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(succeeded.get()).isEqualTo(ROOM);
        assertThat(refused.get()).isEqualTo(THREADS - ROOM);
        assertThat(jdbc.sql("SELECT count(*) FROM clips WHERE owner_id = :u").param("u", user)
                .query(Integer.class).single()).isEqualTo(ROOM);
        ClipTestSupport.clean(jdbc);
    }
}
