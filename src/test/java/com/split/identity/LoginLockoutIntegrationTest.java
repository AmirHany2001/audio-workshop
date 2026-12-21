package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** Account lockout (5 wrong passwords, 15 minutes) for existing and unknown emails, against a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class LoginLockoutIntegrationTest {

    private static final String EMAIL = "lock-alice@example.com";
    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", EMAIL).param("h", passwordEncoder.encode(PASSWORD)).update();
    }

    private ResultActions login(String email, String password) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void failTimes(String email, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(email, "wrong password").andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }

    private int failedCount() {
        return jdbc.sql("SELECT failed_login_count FROM users WHERE email = :e").param("e", EMAIL)
                .query(Integer.class).single();
    }

    private boolean isLocked() {
        return jdbc.sql("SELECT locked_until IS NOT NULL AND locked_until > now() FROM users WHERE email = :e")
                .param("e", EMAIL).query(Boolean.class).single();
    }

    private static String strip(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\",?", "");
    }

    @Test
    void fiveWrongPasswordsLockTheAccountAndEvenTheCorrectPasswordIsRefused() throws Exception {
        failTimes(EMAIL, 5);

        assertThat(failedCount()).isEqualTo(5);
        assertThat(isLocked()).isTrue();
        MvcResult locked = login(EMAIL, PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS")).andReturn();
        long retryAfter = Long.parseLong(locked.getResponse().getHeader("Retry-After"));
        assertThat(retryAfter).isBetween(1L, 15L * 60 + 1);   // rounded up to a whole second, so a lock set a moment ago can show 901
    }

    @Test
    void theCounterIsSavedEvenThoughEveryFailureAnswers401() throws Exception {
        failTimes(EMAIL, 3);

        assertThat(failedCount()).isEqualTo(3);   // not rolled back with the 401
        assertThat(isLocked()).isFalse();
    }

    @Test
    void correctPasswordResetsTheCounter() throws Exception {
        failTimes(EMAIL, 3);

        login(EMAIL, PASSWORD).andExpect(status().isOk());

        assertThat(failedCount()).isZero();
        failTimes(EMAIL, 4);   // starts from zero again, so 4 failures do not lock
        assertThat(isLocked()).isFalse();
    }

    @Test
    void anExpiredLockAllowsLoginAndResetsTheCounter() throws Exception {
        failTimes(EMAIL, 5);
        jdbc.sql("UPDATE users SET locked_until = now() - interval '1 second'").update();

        login(EMAIL, PASSWORD).andExpect(status().isOk());

        assertThat(failedCount()).isZero();
        assertThat(jdbc.sql("SELECT locked_until FROM users").query(java.sql.Timestamp.class).optional()).isEmpty();
    }

    @Test
    void aWrongPasswordAfterAnExpiredLockStartsCountingFromOneAndDoesNotLockAgainAtOnce() throws Exception {
        failTimes(EMAIL, 5);
        jdbc.sql("UPDATE users SET locked_until = now() - interval '1 second'").update();

        login(EMAIL, "wrong password").andExpect(status().isUnauthorized());

        assertThat(failedCount()).isEqualTo(1);
        assertThat(isLocked()).isFalse();
    }

    @Test
    void failuresWhileLockedAreNotCountedFurther() throws Exception {
        failTimes(EMAIL, 5);

        login(EMAIL, "wrong password").andExpect(status().isTooManyRequests());

        assertThat(failedCount()).isEqualTo(5);
    }

    @Test
    void simultaneousWrongPasswordsAreAllCounted() throws Exception {
        int attempts = 5;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return login(EMAIL, "wrong password").andReturn().getResponse().getStatus();
                }));
            }
            start.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(401);
            }
        } finally {
            pool.shutdownNow();
        }

        // A read-then-write counter would lose updates here and end below 5.
        assertThat(failedCount()).isEqualTo(attempts);
        assertThat(isLocked()).isTrue();
    }

    @Test
    void anEmailThatDoesNotExistIsLockedTheSameWayAsOneThatDoes() throws Exception {
        String unknown = "nobody-" + System.nanoTime() + "@example.com";
        failTimes(unknown, 5);

        String unknownBody = login(unknown, "wrong password").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS")).andReturn().getResponse()
                .getContentAsString();

        failTimes(EMAIL, 5);
        MvcResult known = login(EMAIL, "wrong password").andExpect(status().isTooManyRequests()).andReturn();

        // Same status, same code, same message, and a Retry-After on both: nothing tells the two apart.
        assertThat(strip(known.getResponse().getContentAsString())).isEqualTo(strip(unknownBody));
        assertThat(known.getResponse().getHeader("Retry-After")).isNotNull();
    }

    @Test
    void theUnknownEmailLockIgnoresCaseAndSpaces() throws Exception {
        String unknown = "nobody-" + System.nanoTime() + "@example.com";
        failTimes(unknown, 5);

        login(" " + unknown.toUpperCase() + " ", "wrong password").andExpect(status().isTooManyRequests());
    }

    @Test
    void googleOnlyAccountCountsFailuresLikeAnyOther() throws Exception {
        jdbc.sql("INSERT INTO users (email, google_sub) VALUES ('lock-g@example.com', 'sub-lock')").update();

        failTimes("lock-g@example.com", 5);

        login("lock-g@example.com", PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    void lockedMessageIsTranslated() throws Exception {
        failTimes(EMAIL, 5);

        mvc.perform(post("/api/v1/auth/login").header("Accept-Language", "ar")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"x\"}".formatted(EMAIL)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("محاولات تسجيل دخول فاشلة كثيرة. حاول مرة أخرى لاحقًا."));
    }
}
