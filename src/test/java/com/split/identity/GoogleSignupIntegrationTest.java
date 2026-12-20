package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.config.AppProperties;
import com.split.platform.TokenHasher;
import com.split.support.PostgresTestConfig;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** A first Google sign-in end to end: the handler sets the pending cookie, then POST /auth/google/invite finishes it. */
@SpringBootTest(properties = {"app.google.client-id=test-client-id", "app.google.client-secret=test-client-secret",
        "app.google.frontend-base-url=https://app.example.test/"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class GoogleSignupIntegrationTest {

    private static final String CODE = "test-invite-code-9";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    GoogleLoginSuccessHandler successHandler;
    @Autowired
    JwtEncoder encoder;
    @Autowired
    AccessTokenService accessTokens;
    @Autowired
    AppProperties properties;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM banned_emails").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM invite_codes").update();
        setMode("INVITE_ONLY");
    }

    private void setMode(String mode) {
        jdbc.sql("UPDATE app_settings SET value = :v WHERE key = 'registration_mode'").param("v", mode).update();
    }

    private void invite(int maxUses) {
        jdbc.sql("INSERT INTO invite_codes (code_hash, max_uses) VALUES (:h, :m)")
                .param("h", TokenHasher.sha256Hex(InviteCodes.normalize(CODE))).param("m", maxUses).update();
    }

    /** Runs the Google login for a person with no account and returns the value of the pending cookie. */
    private String pendingCookieFor(String sub, String email) throws Exception {
        Instant now = Instant.now();
        var idToken = new OidcIdToken("id", now, now.plusSeconds(3600),
                Map.of("sub", sub, "email", email, "email_verified", true));
        var authorities = List.of(new SimpleGrantedAuthority("OIDC_USER"));
        var login = new OAuth2AuthenticationToken(new DefaultOidcUser(authorities, idToken), authorities, "google");
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(new MockHttpSession());
        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(request, response, login);
        String header = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(header).as("pending cookie").startsWith("aw_gsignup=");
        return header.substring("aw_gsignup=".length(), header.indexOf(';'));
    }

    private ResultActions finish(String cookie, String body, String language) throws Exception {
        var request = post("/api/v1/auth/google/invite").contentType(MediaType.APPLICATION_JSON).content(body)
                .header("X-Requested-With", "audio-workshop");
        if (cookie != null) {
            request.cookie(new Cookie("aw_gsignup", cookie));
        }
        if (language != null) {
            request.header("Accept-Language", language);
        }
        return mvc.perform(request);
    }

    private static String body(String code, boolean terms) {
        return "{\"inviteCode\":%s,\"acceptTerms\":%s}".formatted(code == null ? "null" : "\"" + code + "\"", terms);
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    @Test
    void validInviteCreatesAVerifiedGoogleAccountAndSignsIn() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-new", "new@example.com");

        var result = finish(cookie, body(CODE, true), "ar").andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty()).andReturn();

        List<String> cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).anyMatch(c -> c.startsWith("aw_refresh=") && c.contains("HttpOnly"));
        assertThat(cookies).anyMatch(c -> c.startsWith("aw_gsignup=;") || c.startsWith("aw_gsignup=") && c.contains("Max-Age=0"));
        Map<String, Object> user = jdbc.sql("SELECT * FROM users").query().singleRow();
        assertThat(user.get("email")).isEqualTo("new@example.com");
        assertThat(user.get("google_sub")).isEqualTo("sub-new");
        assertThat(user.get("password_hash")).isNull();
        assertThat(user.get("email_verified_at")).isNotNull();
        assertThat(user.get("preferred_language")).isEqualTo("ar");
        assertThat(user.get("invite_code_id")).isNotNull();
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM user_consents")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM mail_outbox")).isZero();   // no verification mail: Google proved it
    }

    @Test
    void theIdentityComesFromTheSignedCookieNotFromTheBody() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-real", "real@example.com");

        // The body has no place for an e-mail or a sub: extra fields change nothing.
        finish(cookie, "{\"inviteCode\":\"" + CODE + "\",\"acceptTerms\":true,\"email\":\"admin@example.com\","
                + "\"googleSub\":\"sub-evil\",\"role\":\"ADMIN\"}", null).andExpect(status().isOk());

        Map<String, Object> user = jdbc.sql("SELECT email, google_sub, role FROM users").query().singleRow();
        assertThat(user.get("email")).isEqualTo("real@example.com");
        assertThat(user.get("google_sub")).isEqualTo("sub-real");
        assertThat(user.get("role")).isEqualTo("USER");
    }

    @Test
    void anAddressBannedAfterTheLoginCannotFinishTheSignUpAndKeepsItsInvite() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-late", "late@example.com");
        jdbc.sql("INSERT INTO banned_emails (email) VALUES ('late@example.com')").update();

        finish(cookie, body(CODE, true), null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"));

        assertThat(count("SELECT count(*) FROM users")).isZero();
        assertThat(count("SELECT used_count FROM invite_codes")).isZero();
    }

    @Test
    void wrongOrMissingInviteCreatesNothingAndTheCookieStaysUsable() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-a", "a@example.com");

        finish(cookie, body("wrong-code", true), null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        finish(cookie, body(null, true), null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        finish(cookie, body(CODE, false), null).andExpect(status().isBadRequest());
        assertThat(count("SELECT count(*) FROM users")).isZero();

        finish(cookie, body(CODE, true), null).andExpect(status().isOk());   // the same cookie, now with a good code
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
    }

    @Test
    void openModeNeedsNoInviteButStillNeedsTheTerms() throws Exception {
        setMode("OPEN");
        String cookie = pendingCookieFor("sub-o", "o@example.com");

        finish(cookie, body(null, false), null).andExpect(status().isBadRequest());
        finish(cookie, body(null, true), null).andExpect(status().isOk());

        assertThat(jdbc.sql("SELECT invite_code_id FROM users").query(Long.class).optional()).isEmpty();
    }

    @Test
    void registrationClosedAfterTheGoogleLoginStillRefuses() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-c", "c@example.com");
        setMode("CLOSED");

        finish(cookie, body(CODE, true), null).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));
        assertThat(count("SELECT used_count FROM invite_codes")).isZero();
    }

    @Test
    void unverifiedOldAccountWithTheSameEmailIsReplacedAndItsPasswordIsGone() throws Exception {
        invite(1);
        jdbc.sql("INSERT INTO users (email, password_hash) VALUES ('victim@example.com', 'attacker-hash')").update();
        jdbc.sql("INSERT INTO mail_outbox (user_id, type) SELECT id, 'VERIFY_EMAIL' FROM users").update();
        String cookie = pendingCookieFor("sub-victim", "victim@example.com");

        finish(cookie, body(CODE, true), null).andExpect(status().isOk());

        Map<String, Object> user = jdbc.sql("SELECT * FROM users").query().singleRow();   // exactly one row
        assertThat(user.get("google_sub")).isEqualTo("sub-victim");
        assertThat(user.get("password_hash")).isNull();   // the attacker's password did not survive
        assertThat(count("SELECT count(*) FROM mail_outbox")).isZero();   // its dependent rows went with it
    }

    @Test
    void anAccountVerifiedBetweenTheLoginAndTheInviteIsNotReplaced() throws Exception {
        invite(1);
        jdbc.sql("INSERT INTO users (email, password_hash) VALUES ('late@example.com', 'x')").update();
        String cookie = pendingCookieFor("sub-late", "late@example.com");
        jdbc.sql("UPDATE users SET email_verified_at = now()").update();   // the real owner confirmed meanwhile

        finish(cookie, body(CODE, true), null).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("GOOGLE_SIGNUP_INVALID"));

        assertThat(jdbc.sql("SELECT password_hash FROM users").query(String.class).single()).isEqualTo("x");
        assertThat(count("SELECT used_count FROM invite_codes")).isZero();   // the invite use was given back
    }

    @Test
    void missingTamperedExpiredAndWrongKindCookiesAreRefused() throws Exception {
        invite(5);
        String good = pendingCookieFor("sub-t", "t@example.com");
        String tampered = good.substring(0, good.length() - 3) + (good.endsWith("AAA") ? "BBB" : "AAA");
        JwtClaimsSet expiredClaims = JwtClaimsSet.builder().issuer(properties.jwt().issuer())
                .audience(List.of(properties.jwt().audience() + ":google-signup"))
                .issuedAt(Instant.now().minusSeconds(3600)).expiresAt(Instant.now().minusSeconds(60))
                .claim("purpose", "google-signup").claim("google_sub", "s").claim("email", "e@example.com").build();
        String expired = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),
                expiredClaims)).getTokenValue();
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('u@example.com', 'x', now())")
                .update();
        String accessToken = accessTokens.issue(userEntity()).value();   // a real, correctly signed token of another kind

        for (String bad : new String[] {null, "garbage", tampered, expired, accessToken}) {
            finish(bad, body(CODE, true), null).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("GOOGLE_SIGNUP_INVALID"));
        }
        assertThat(count("SELECT count(*) FROM users WHERE google_sub IS NOT NULL")).isZero();
        assertThat(count("SELECT used_count FROM invite_codes")).isZero();
    }

    @Test
    void aPendingCookieIsNotAnAccessToken() throws Exception {
        String cookie = pendingCookieFor("sub-x", "x@example.com");

        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + cookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theCustomHeaderIsRequired() throws Exception {
        invite(1);
        String cookie = pendingCookieFor("sub-h", "h@example.com");

        mvc.perform(post("/api/v1/auth/google/invite").contentType(MediaType.APPLICATION_JSON)
                        .content(body(CODE, true)).cookie(new Cookie("aw_gsignup", cookie)))
                .andExpect(status().isForbidden());
        assertThat(count("SELECT count(*) FROM users")).isZero();
    }

    @Test
    void simultaneousSubmitsOfTheSameCookieCreateOneUserAndUseOneInvite() throws Exception {
        invite(5);
        String cookie = pendingCookieFor("sub-race", "race@example.com");
        int attempts = 6;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return finish(cookie, body(CODE, true), null).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(s -> s == 200).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 401).hasSize(attempts - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);
    }

    private com.split.user.User userEntity() {
        return users.findAll().get(0);
    }

    @Autowired
    com.split.user.UserRepository users;
}
