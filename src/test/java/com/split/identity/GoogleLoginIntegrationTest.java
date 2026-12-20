package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import jakarta.servlet.http.Cookie;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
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
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * The Google login with a configured client. Google itself is never called: we check the redirect we build for it,
 * and we hand the success handler the identity Spring would build after a real login (OidcUser).
 */
@SpringBootTest(properties = {"app.google.client-id=test-client-id", "app.google.client-secret=test-client-secret",
        "app.google.frontend-base-url=https://app.example.test/"})
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class GoogleLoginIntegrationTest {

    private static final String CALLBACK_BASE = "https://app.example.test/auth/callback";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    GoogleLoginSuccessHandler successHandler;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM banned_emails").update();
        jdbc.sql("DELETE FROM users").update();
        setMode("INVITE_ONLY");
    }

    private void googleUser(String email, String sub, String status) {
        jdbc.sql("INSERT INTO users (email, google_sub, status, email_verified_at) VALUES (:e, :s, :st, now())")
                .param("e", email).param("s", sub).param("st", status).update();
    }

    private void setMode(String mode) {
        jdbc.sql("UPDATE app_settings SET value = :v WHERE key = 'registration_mode'").param("v", mode).update();
    }

    private static OAuth2AuthenticationToken googleLogin(String sub, String email) {
        return googleLogin(sub, email, true);
    }

    private static OAuth2AuthenticationToken googleLogin(String sub, String email, boolean emailVerified) {
        Instant now = Instant.now();
        OidcIdToken idToken = new OidcIdToken("id-token-value", now, now.plusSeconds(3600),
                Map.of("sub", sub, "email", email, "email_verified", emailVerified));
        var authorities = List.of(new SimpleGrantedAuthority("OIDC_USER"));
        OidcUser principal = new DefaultOidcUser(authorities, idToken);
        return new OAuth2AuthenticationToken(principal, authorities, "google");
    }

    private MockHttpServletResponse runSuccessHandler(MockHttpSession session, OAuth2AuthenticationToken login)
            throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        successHandler.onAuthenticationSuccess(request, response, login);
        return response;
    }

    @Test
    void startRedirectsToGoogleWithStateNonceAndPkce() throws Exception {
        MvcResult result = mvc.perform(get("/api/v1/auth/oauth2/authorization/google"))
                .andExpect(status().isFound()).andReturn();

        String location = result.getResponse().getHeader(HttpHeaders.LOCATION);
        assertThat(location).startsWith("https://accounts.google.com/o/oauth2/v2/auth?");
        String decoded = URLDecoder.decode(location, StandardCharsets.UTF_8);
        assertThat(decoded).contains("response_type=code").contains("client_id=test-client-id")
                .contains("scope=openid profile email")
                // from configuration, not from the Host header of the request (slash at the end was trimmed)
                .contains("redirect_uri=https://app.example.test/api/v1/auth/oauth2/callback")
                .contains("state=").contains("nonce=").contains("code_challenge_method=S256")
                .contains("code_challenge=").doesNotContain("test-client-secret");
        assertThat(result.getRequest().getSession(false)).as("state is kept in the short session").isNotNull();
    }

    @Test
    void forgedCallbackWithoutAMatchingStartIsRefused() throws Exception {
        mvc.perform(get("/api/v1/auth/oauth2/callback").param("code", "forged").param("state", "forged"))
                .andExpect(status().isFound())
                .andExpect(result -> assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION))
                        .isEqualTo(CALLBACK_BASE + "?error=GOOGLE_LOGIN_FAILED"));
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens").query(Integer.class).single()).isZero();
    }

    @Test
    void pressingCancelAtGoogleComesBackAsAccessDenied() throws Exception {
        MvcResult start = mvc.perform(get("/api/v1/auth/oauth2/authorization/google")).andReturn();
        String location = URLDecoder.decode(start.getResponse().getHeader(HttpHeaders.LOCATION),
                StandardCharsets.UTF_8);
        String state = location.replaceAll(".*[?&]state=([^&]+).*", "$1");

        mvc.perform(get("/api/v1/auth/oauth2/callback").param("error", "access_denied").param("state", state)
                        .session((MockHttpSession) start.getRequest().getSession(false)))
                .andExpect(status().isFound())
                .andExpect(result -> assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION))
                        .isEqualTo(CALLBACK_BASE + "?error=GOOGLE_ACCESS_DENIED"));
    }

    @Test
    void knownGoogleUserGetsOurRefreshCookieAndNoTokenInTheUrl() throws Exception {
        googleUser("g@example.com", "sub-123", "ACTIVE");
        MockHttpSession session = new MockHttpSession();

        MockHttpServletResponse response = runSuccessHandler(session, googleLogin("sub-123", "g@example.com"));

        String redirect = response.getRedirectedUrl();
        assertThat(redirect).isEqualTo(CALLBACK_BASE + "?status=ok");   // nothing secret in the URL
        String setCookie = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith("aw_refresh=").contains("HttpOnly");
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL")
                .query(Integer.class).single()).isEqualTo(1);
        assertThat(session.isInvalid()).as("the OAuth session must not linger").isTrue();

        // The frontend's next step: the cookie turns into an access token.
        String cookieValue = setCookie.substring("aw_refresh=".length(), setCookie.indexOf(';'));
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie("aw_refresh", cookieValue))
                        .header("X-Requested-With", "audio-workshop").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk());
    }

    @Test
    void unknownGoogleAccountCreatesNothingYetAndAsksForAnInviteCode() throws Exception {
        setMode("INVITE_ONLY");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-unknown", "new@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?status=invite_required");
        String pending = response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(pending).startsWith("aw_gsignup=").contains("HttpOnly").contains("Path=/api/v1/auth/google");
        assertThat(pending).doesNotContain("new@example.com");   // signed, not readable as plain text in the URL or header name
        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens").query(Integer.class).single()).isZero();
    }

    @Test
    void openModeAsksOnlyForTheTerms() throws Exception {
        setMode("OPEN");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-open", "open@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?status=terms_required");
    }

    @Test
    void closedModeRefusesANewGoogleUser() throws Exception {
        setMode("CLOSED");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-closed", "closed@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=REGISTRATION_CLOSED");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void aBannedAddressIsRefusedAtTheGoogleLoginAndNothingIsCreated() throws Exception {
        jdbc.sql("INSERT INTO banned_emails (email) VALUES ('Banned@Example.com')").update();

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-banned", "banned@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=ACCOUNT_BANNED");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void googleEmailThatGoogleDoesNotVouchForIsRefusedEvenForAKnownSub() throws Exception {
        googleUser("v@example.com", "sub-v", "ACTIVE");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-v", "v@example.com", false));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=GOOGLE_EMAIL_UNVERIFIED");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
    }

    @Test
    void verifiedAccountWithTheSameEmailGetsGoogleAttachedAndKeepsItsPassword() throws Exception {
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('mail@example.com', 'x', now())")
                .update();

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-link", "Mail@Example.com"));   // different letter case on purpose

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?status=ok");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("aw_refresh=");
        var row = jdbc.sql("SELECT google_sub, password_hash FROM users").query().singleRow();
        assertThat(row.get("google_sub")).isEqualTo("sub-link");
        assertThat(row.get("password_hash")).isEqualTo("x");
        assertThat(jdbc.sql("SELECT count(*) FROM users").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void unverifiedAccountWithTheSameEmailIsNeverLinked() throws Exception {
        setMode("INVITE_ONLY");
        // What an attacker leaves behind: a password account for somebody else's address that nobody confirmed.
        jdbc.sql("INSERT INTO users (email, password_hash) VALUES ('victim@example.com', 'attacker-password-hash')")
                .update();

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-victim", "victim@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?status=invite_required");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).startsWith("aw_gsignup=");
        assertThat(jdbc.sql("SELECT google_sub FROM users").query(String.class).optional()).isEmpty();
    }

    @Test
    void accountThatAlreadyHasAnotherGoogleAccountIsNotTakenOver() throws Exception {
        googleUser("shared@example.com", "sub-first", "ACTIVE");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-second", "shared@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=GOOGLE_LINK_CONFLICT");
        assertThat(jdbc.sql("SELECT google_sub FROM users").query(String.class).single()).isEqualTo("sub-first");
    }

    @Test
    void suspendedAccountIsNotLinked() throws Exception {
        jdbc.sql("INSERT INTO users (email, password_hash, status, email_verified_at) "
                + "VALUES ('susp@example.com', 'x', 'SUSPENDED', now())").update();

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-s", "susp@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=ACCOUNT_SUSPENDED");
        assertThat(jdbc.sql("SELECT google_sub FROM users").query(String.class).optional()).isEmpty();
    }

    @Test
    void suspendedGoogleUserIsRefused() throws Exception {
        googleUser("s@example.com", "sub-susp", "SUSPENDED");

        MockHttpServletResponse response = runSuccessHandler(new MockHttpSession(),
                googleLogin("sub-susp", "s@example.com"));

        assertThat(response.getRedirectedUrl()).isEqualTo(CALLBACK_BASE + "?error=ACCOUNT_SUSPENDED");
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens").query(Integer.class).single()).isZero();
    }

    @Test
    void theRestOfTheApiStaysStateless() throws Exception {
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('p@example.com', "
                + "'$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5BUc5qk1q.aYMHb6Z9DLEknNf2XxK', now())").update();

        MvcResult login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"p@example.com\",\"password\":\"wrong password here\"}")).andReturn();
        MvcResult me = mvc.perform(get("/api/v1/me")).andReturn();

        assertThat(login.getRequest().getSession(false)).isNull();
        assertThat(me.getRequest().getSession(false)).isNull();
        assertThat(me.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    }

    @Test
    void otherPathsUnderTheOauthPrefixAreDenied() throws Exception {
        mvc.perform(get("/api/v1/auth/oauth2/anything-else")).andExpect(status().is4xxClientError());
    }
}
