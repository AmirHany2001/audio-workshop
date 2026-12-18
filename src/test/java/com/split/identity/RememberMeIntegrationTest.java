package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.platform.TokenHasher;
import com.split.support.PostgresTestConfig;
import jakarta.servlet.http.Cookie;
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

/** "Remember me" (S1-26): a session login dies with the browser and in 12 hours; the choice survives rotation. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class RememberMeIntegrationTest {

    private static final String EMAIL = "rita@example.com";
    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @BeforeEach
    void seed() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", EMAIL).param("h", passwordEncoder.encode(PASSWORD)).update();
    }

    private MvcResult login(String extra) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"%s\"%s}".formatted(EMAIL, PASSWORD, extra);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn();
    }

    private static String cookieValue(MvcResult result) {
        String header = result.getResponse().getHeader("Set-Cookie");
        return header.substring("aw_refresh=".length(), header.indexOf(';'));
    }

    private MvcResult refresh(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "audio-workshop")
                .cookie(new Cookie("aw_refresh", token))).andExpect(status().isOk()).andReturn();
    }

    private double hoursUntilExpiry(String raw) {
        return jdbc.sql("SELECT extract(epoch FROM (expires_at - now())) / 3600 FROM refresh_tokens WHERE token_hash = :h")
                .param("h", TokenHasher.sha256Hex(raw)).query(Double.class).single();
    }

    @Test
    void rememberMeGivesAFourteenDayCookieAndRow() throws Exception {
        MvcResult result = login(",\"rememberMe\":true");

        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("Max-Age=1209600");
        assertThat(hoursUntilExpiry(cookieValue(result))).isBetween(14 * 24 - 0.1, 14 * 24.0);
    }

    @Test
    void withoutRememberMeTheCookieHasNoMaxAgeAndTheRowExpiresInTwelveHours() throws Exception {
        MvcResult result = login("");   // the field is missing: the safe default is a session login

        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertThat(setCookie).doesNotContain("Max-Age").doesNotContain("Expires").contains("HttpOnly");
        assertThat(hoursUntilExpiry(cookieValue(result))).isBetween(11.9, 12.0);
        assertThat(jdbc.sql("SELECT persistent FROM refresh_tokens").query(Boolean.class).single()).isFalse();
    }

    @Test
    void rotationKeepsTheChoice() throws Exception {
        String session = cookieValue(login(",\"rememberMe\":false"));
        MvcResult rotated = refresh(session);
        assertThat(rotated.getResponse().getHeader("Set-Cookie")).doesNotContain("Max-Age");
        assertThat(hoursUntilExpiry(cookieValue(rotated))).isLessThanOrEqualTo(12.0);

        String persistent = cookieValue(login(",\"rememberMe\":true"));
        MvcResult rotatedPersistent = refresh(persistent);
        assertThat(rotatedPersistent.getResponse().getHeader("Set-Cookie")).contains("Max-Age=1209600");
    }

    @Test
    void aSessionLoginOlderThanTwelveHoursIsRefusedEvenIfTheBrowserStillSendsTheCookie() throws Exception {
        String raw = cookieValue(login(""));
        jdbc.sql("UPDATE refresh_tokens SET expires_at = now() - interval '1 minute' WHERE token_hash = :h")
                .param("h", TokenHasher.sha256Hex(raw)).update();

        mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "audio-workshop")
                .cookie(new Cookie("aw_refresh", raw))).andExpect(status().isUnauthorized());
    }

    @Test
    void registrationModeIsPublicAndFollowsTheSetting() throws Exception {
        jdbc.sql("UPDATE app_settings SET value = 'INVITE_ONLY' WHERE key = 'registration_mode'").update();
        mvc.perform(get("/api/v1/auth/registration-mode")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("INVITE_ONLY"));

        jdbc.sql("UPDATE app_settings SET value = 'OPEN' WHERE key = 'registration_mode'").update();
        mvc.perform(get("/api/v1/auth/registration-mode")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("OPEN"));

        jdbc.sql("UPDATE app_settings SET value = 'INVITE_ONLY' WHERE key = 'registration_mode'").update();
    }
}
