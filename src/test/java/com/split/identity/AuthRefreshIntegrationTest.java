package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.platform.TokenHasher;
import com.split.support.PostgresTestConfig;
import jakarta.servlet.http.Cookie;
import java.util.List;
import java.util.concurrent.Callable;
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

/** Refresh token rotation, reuse detection, logout, the cookie and CORS, against a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AuthRefreshIntegrationTest {

    private static final String EMAIL = "alice@example.com";
    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final String MARKER = "X-Requested-With";
    private static final String MARKER_VALUE = "audio-workshop";
    private static final String ORIGIN = "https://audio-workshop-frontend.vercel.app";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();   // refresh_tokens go with them (ON DELETE CASCADE)
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", EMAIL).param("h", passwordEncoder.encode(PASSWORD)).update();
    }

    private ResultActions login() throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"%s\",\"rememberMe\":true}".formatted(EMAIL, PASSWORD);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** The raw token inside a Set-Cookie header. */
    private static String cookieValue(MvcResult result) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).startsWith("aw_refresh=");
        return setCookie.substring("aw_refresh=".length(), setCookie.indexOf(';'));
    }

    private String loginAndGetRefreshToken() throws Exception {
        return cookieValue(login().andExpect(status().isOk()).andReturn());
    }

    private ResultActions refresh(String token) throws Exception {
        var request = post("/api/v1/auth/refresh").header(MARKER, MARKER_VALUE);
        if (token != null) {
            request.cookie(new Cookie("aw_refresh", token));
        }
        return mvc.perform(request);
    }

    private ResultActions logout(String token) throws Exception {
        var request = post("/api/v1/auth/logout").header(MARKER, MARKER_VALUE);
        if (token != null) {
            request.cookie(new Cookie("aw_refresh", token));
        }
        return mvc.perform(request);
    }

    private void ageRotation(String rawToken, int seconds) {
        jdbc.sql("UPDATE refresh_tokens SET rotated_at = now() - make_interval(secs => :s) WHERE token_hash = :h")
                .param("s", seconds).param("h", TokenHasher.sha256Hex(rawToken)).update();
    }

    private long liveTokens() {
        return jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL").query(Long.class).single();
    }

    // ---- login sets the cookie ----

    @Test
    void loginSetsAnHttpOnlySameSiteCookieAndStoresOnlyTheHash() throws Exception {
        MvcResult result = login().andExpect(status().isOk()).andReturn();
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        String raw = cookieValue(result);

        assertThat(setCookie).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/api/v1/auth")
                .contains("Max-Age=1209600");   // 14 days (remember me); Secure is off in the dev profile used by tests
        assertThat(result.getResponse().getContentAsString()).doesNotContain(raw);   // never in the body

        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE token_hash = :h")
                .param("h", TokenHasher.sha256Hex(raw)).query(Long.class).single()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE token_hash = :h")
                .param("h", raw).query(Long.class).single()).isZero();   // the raw value is not stored
    }

    // ---- rotation ----

    @Test
    void refreshGivesANewAccessTokenAndANewRefreshToken() throws Exception {
        String first = loginAndGetRefreshToken();

        MvcResult result = refresh(first).andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andReturn();
        String second = cookieValue(result);

        assertThat(second).isNotEqualTo(first);
        // Same login family, the old token is marked rotated.
        assertThat(jdbc.sql("SELECT count(DISTINCT family_id) FROM refresh_tokens").query(Long.class).single())
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE rotated_at IS NOT NULL")
                .query(Long.class).single()).isEqualTo(1);
        // The new token works too.
        refresh(second).andExpect(status().isOk());
    }

    @Test
    void refreshWithoutTheMarkerHeaderIs403() throws Exception {
        String token = loginAndGetRefreshToken();

        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("aw_refresh", token)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(post("/api/v1/auth/refresh").header(MARKER, "something-else")
                        .cookie(new Cookie("aw_refresh", token)))
                .andExpect(status().isForbidden());
        // Nothing was consumed by the refused attempts.
        refresh(token).andExpect(status().isOk());
    }

    @Test
    void missingOrGarbageCookieIs401RefreshInvalid() throws Exception {
        refresh(null).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
        refresh("garbage").andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    @Test
    void refreshErrorIsTranslated() throws Exception {
        mvc.perform(post("/api/v1/auth/refresh").header(MARKER, MARKER_VALUE).header("Accept-Language", "ar"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("انتهت جلستك. سجّل الدخول مرة أخرى."));
    }

    @Test
    void expiredTokenIsInvalid() throws Exception {
        String token = loginAndGetRefreshToken();
        jdbc.sql("UPDATE refresh_tokens SET expires_at = now() - interval '1 second'").update();

        refresh(token).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    // ---- reuse detection ----

    @Test
    void reusingARotatedTokenAfterTheGraceWindowRevokesTheWholeFamily() throws Exception {
        String first = loginAndGetRefreshToken();
        String second = cookieValue(refresh(first).andExpect(status().isOk()).andReturn());
        ageRotation(first, 60);   // pretend the first exchange happened a minute ago

        refresh(first).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_REUSED"));

        // The revoke survived the 401: the legitimate newest token is dead as well.
        assertThat(liveTokens()).isZero();
        refresh(second).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_INVALID"));
    }

    @Test
    void replayInsideTheGraceWindowIsAcceptedAndRevokesNothing() throws Exception {
        String first = loginAndGetRefreshToken();
        refresh(first).andExpect(status().isOk());

        // The same token again right away (two tabs at once): a new child, no theft alarm.
        refresh(first).andExpect(status().isOk());

        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NOT NULL")
                .query(Long.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens").query(Long.class).single()).isEqualTo(3);
    }

    @Test
    void twoRefreshesWithTheSameTokenAtTheSameMomentBothSucceed() throws Exception {
        String token = loginAndGetRefreshToken();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Integer> call = () -> {
                start.await();
                return refresh(token).andReturn().getResponse().getStatus();
            };
            Future<Integer> a = pool.submit(call);
            Future<Integer> b = pool.submit(call);
            start.countDown();

            // The row lock makes the second wait; it then sees the first result and falls in the grace window.
            assertThat(List.of(a.get(), b.get())).containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NOT NULL")
                .query(Long.class).single()).isZero();
    }

    @Test
    void suspendedUserCannotRefreshAndTheFamilyIsRevoked() throws Exception {
        String token = loginAndGetRefreshToken();
        jdbc.sql("UPDATE users SET status = 'SUSPENDED'").update();

        refresh(token).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("REFRESH_INVALID"));

        assertThat(liveTokens()).isZero();
    }

    // ---- logout ----

    @Test
    void logoutRevokesTheFamilyClearsTheCookieAndIsIdempotent() throws Exception {
        String token = loginAndGetRefreshToken();

        MvcResult result = logout(token).andExpect(status().isNoContent()).andReturn();
        assertThat(result.getResponse().getHeader("Set-Cookie")).startsWith("aw_refresh=;").contains("Max-Age=0")
                .contains("Path=/api/v1/auth");
        assertThat(liveTokens()).isZero();
        refresh(token).andExpect(status().isUnauthorized());

        logout(token).andExpect(status().isNoContent());   // again: still fine
        logout(null).andExpect(status().isNoContent());    // no cookie at all: still fine
    }

    @Test
    void logoutWithoutTheMarkerHeaderIs403AndKeepsTheSession() throws Exception {
        String token = loginAndGetRefreshToken();

        mvc.perform(post("/api/v1/auth/logout").cookie(new Cookie("aw_refresh", token)))
                .andExpect(status().isForbidden());

        assertThat(liveTokens()).isEqualTo(1);
    }

    // ---- CORS ----

    @Test
    void preflightFromTheFrontendIsAllowed() throws Exception {
        mvc.perform(options("/api/v1/auth/refresh").header("Origin", ORIGIN)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "x-requested-with"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", ORIGIN));
    }

    @Test
    void preflightFromAnotherSiteIsRefused() throws Exception {
        mvc.perform(options("/api/v1/auth/refresh").header("Origin", "https://evil.example")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "x-requested-with"))
                .andExpect(status().isForbidden());
    }
}
