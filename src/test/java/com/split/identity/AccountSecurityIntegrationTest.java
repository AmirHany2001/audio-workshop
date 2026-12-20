package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** The account screen's endpoints: profile flag, change password, sign out everywhere, and the lock on deletion. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AccountSecurityIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final String NEW_PASSWORD = "Another-Strong-Pass-7";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        user("alice@example.com", encoder.encode(PASSWORD));
    }

    private long user(String email, String hash) {
        return jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now()) RETURNING id")
                .param("e", email).param("h", hash).query(Long.class).single();
    }

    private void googleUser(String email) {
        jdbc.sql("INSERT INTO users (email, google_sub, email_verified_at) VALUES (:e, :s, now())")
                .param("e", email).param("s", "sub-" + email).update();
    }

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))).andReturn();
    }

    private String token(MvcResult login) throws Exception {
        return JsonMapper.builder().build().readTree(login.getResponse().getContentAsString())
                .get("accessToken").asString();
    }

    private static String cookie(MvcResult login) {
        String header = login.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        return header.substring("aw_refresh=".length(), header.indexOf(';'));
    }

    private ResultActions refresh(String cookie) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "audio-workshop")
                .cookie(new Cookie("aw_refresh", cookie)));
    }

    private ResultActions changePassword(String token, String current, String next) throws Exception {
        var request = post("/api/v1/me/password").contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next));
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private ResultActions deleteMe(String token, String confirmation) throws Exception {
        return mvc.perform(delete("/api/v1/me").contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .content("{\"confirmation\":\"%s\"}".formatted(confirmation)));
    }

    // ---- profile ---------------------------------------------------------------------------------------------

    @Test
    void theProfileSaysWhetherTheAccountHasAPassword() throws Exception {
        String alice = token(login("alice@example.com", PASSWORD));
        googleUser("gina@example.com");   // a Google-only account has no password hash
        String gina = tokenFor("gina@example.com");

        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasPassword").value(true));
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + gina))
                .andExpect(status().isOk()).andExpect(jsonPath("$.hasPassword").value(false));
    }

    private String tokenFor(String email) {
        long id = jdbc.sql("SELECT id FROM users WHERE email = :e").param("e", email).query(Long.class).single();
        return accessTokens.issue(users.findById(id).orElseThrow()).value();
    }

    @Autowired
    AccessTokenService accessTokens;
    @Autowired
    com.split.user.UserRepository users;

    // ---- sign out everywhere ---------------------------------------------------------------------------------

    @Test
    void signOutEverywhereEndsEveryDevicesSessionAndClearsTheCookie() throws Exception {
        MvcResult phone = login("alice@example.com", PASSWORD);
        MvcResult laptop = login("alice@example.com", PASSWORD);

        MvcResult out = mvc.perform(post("/api/v1/me/logout-all")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token(laptop)))
                .andExpect(status().isNoContent()).andReturn();

        assertThat(out.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("aw_refresh=;").contains("Max-Age=0");
        refresh(cookie(phone)).andExpect(status().isUnauthorized());
        refresh(cookie(laptop)).andExpect(status().isUnauthorized());
        assertThat(jdbc.sql("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL").query(Long.class).single())
                .isZero();
    }

    @Test
    void signOutEverywhereNeedsASignedInUser() throws Exception {
        mvc.perform(post("/api/v1/me/logout-all")).andExpect(status().isUnauthorized());
    }

    // ---- change password -------------------------------------------------------------------------------------

    @Test
    void aNewPasswordWorksAndTheOldOneAndEverySessionStop() throws Exception {
        MvcResult here = login("alice@example.com", PASSWORD);
        MvcResult other = login("alice@example.com", PASSWORD);

        MvcResult changed = changePassword(token(here), PASSWORD, NEW_PASSWORD).andExpect(status().isNoContent())
                .andReturn();

        assertThat(changed.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
        refresh(cookie(here)).andExpect(status().isUnauthorized());
        refresh(cookie(other)).andExpect(status().isUnauthorized());
        assertThat(login("alice@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(401);
        assertThat(login("alice@example.com", NEW_PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void aWrongCurrentPasswordIsRefusedAndNothingChanges() throws Exception {
        String token = token(login("alice@example.com", PASSWORD));

        changePassword(token, "Not-The-Password-1", NEW_PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INVALID"));

        assertThat(login("alice@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void wrongCurrentPasswordsLockTheAccountLikeWrongSignInsDo() throws Exception {
        String token = token(login("alice@example.com", PASSWORD));
        for (int i = 0; i < 5; i++) {
            changePassword(token, "Not-The-Password-1", NEW_PASSWORD).andExpect(status().isForbidden());
        }

        // Even the right current password is refused while the lock lasts, and so is signing in.
        changePassword(token, PASSWORD, NEW_PASSWORD).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        assertThat(login("alice@example.com", PASSWORD).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void aWeakNewPasswordIsRefusedWithTheFieldNamed() throws Exception {
        String token = token(login("alice@example.com", PASSWORD));

        changePassword(token, PASSWORD, "alllowercase").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("newPassword"));
    }

    @Test
    void theNewPasswordMustDifferFromTheCurrentOne() throws Exception {
        String token = token(login("alice@example.com", PASSWORD));

        changePassword(token, PASSWORD, PASSWORD).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PASSWORD_UNCHANGED"));
    }

    @Test
    void aGoogleOnlyAccountHasNoPasswordToChange() throws Exception {
        googleUser("gina@example.com");
        String gina = tokenFor("gina@example.com");

        changePassword(gina, PASSWORD, NEW_PASSWORD).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NO_PASSWORD"));
    }

    @Test
    void changingThePasswordNeedsASignedInUser() throws Exception {
        changePassword(null, PASSWORD, NEW_PASSWORD).andExpect(status().isUnauthorized());
    }

    // ---- deletion lock (L80) ---------------------------------------------------------------------------------

    @Test
    void wrongDeletionConfirmationsLockTheAccountAndTheRightOneIsThenRefused() throws Exception {
        String token = token(login("alice@example.com", PASSWORD));
        for (int i = 0; i < 5; i++) {
            deleteMe(token, "wrong-guess").andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("DELETE_CONFIRMATION_INVALID"));
        }

        deleteMe(token, PASSWORD).andExpect(status().isTooManyRequests());

        assertThat(jdbc.sql("SELECT count(*) FROM users WHERE email = 'alice@example.com'").query(Long.class).single())
                .isEqualTo(1);
    }
}
