package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.platform.TokenHasher;
import com.split.support.PostgresTestConfig;
import java.util.Map;
import java.util.regex.Pattern;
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
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

/** Roles, the admin invite endpoint and PATCH /me, against a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AdminAndMeIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final Pattern CODE_FORMAT =
            Pattern.compile("[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}-[0-9A-HJKMNP-TV-Z]{4}");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    ObjectMapper json;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM invite_codes").update();
        jdbc.sql("UPDATE app_settings SET value = 'INVITE_ONLY' WHERE key = 'registration_mode'").update();
        user("admin@example.com", "ADMIN");
        user("user@example.com", "USER");
    }

    private void user(String email, String role) {
        jdbc.sql("INSERT INTO users (email, password_hash, role, email_verified_at) VALUES (:e, :h, :r, now())")
                .param("e", email).param("h", encoder.encode(PASSWORD)).param("r", role).update();
    }

    private String token(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asString();
    }

    private ResultActions createInvite(String token, String body) throws Exception {
        var request = post("/api/v1/admin/invite-codes").contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private ResultActions register(String email, String code) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\",\"inviteCode\":\"%s\",\"acceptTerms\":true}"
                        .formatted(email, PASSWORD, code)));
    }

    private String createdCode(String token, String body) throws Exception {
        String response = createInvite(token, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(response).get("code").asString();
    }

    @Test
    void onlyAnAdminCanCreateInviteCodes() throws Exception {
        createInvite(null, "{}").andExpect(status().isUnauthorized());
        createInvite(token("user@example.com"), "{}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        createInvite(token("admin@example.com"), "{}").andExpect(status().isCreated());
    }

    @Test
    void roleChangeAppliesAtOnceToTheSameToken() throws Exception {
        String token = token("user@example.com");
        createInvite(token, "{}").andExpect(status().isForbidden());

        jdbc.sql("UPDATE users SET role = 'ADMIN' WHERE email = 'user@example.com'").update();

        createInvite(token, "{}").andExpect(status().isCreated());
    }

    @Test
    void codeIsReadableAndOnlyItsHashIsStored() throws Exception {
        String code = createdCode(token("admin@example.com"), null);   // no body: defaults

        assertThat(CODE_FORMAT.matcher(code).matches()).as(code).isTrue();
        Map<String, Object> row = jdbc.sql("SELECT * FROM invite_codes").query().singleRow();
        assertThat(row.get("code_hash")).isEqualTo(TokenHasher.sha256Hex(code.replace("-", "")));
        assertThat(row.values().stream().map(String::valueOf)).noneMatch(v -> v.contains(code.replace("-", "")));
        assertThat(row.get("max_uses")).isEqualTo(1);
        assertThat(row.get("expires_at")).isNull();
    }

    @Test
    void theCodeWorksForRegistrationAndTypingItLooselyIsFine() throws Exception {
        String code = createdCode(token("admin@example.com"), "{\"maxUses\":1}");
        String sloppy = code.toLowerCase().replace("-", " ");   // typed by hand: lower case, spaces

        register("friend@example.com", sloppy).andExpect(status().isAccepted());

        register("late@example.com", code).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));   // the single use is gone
    }

    @Test
    void usesAndExpiryAreHonoured() throws Exception {
        String admin = token("admin@example.com");
        String twice = createdCode(admin, "{\"maxUses\":2,\"expiresInDays\":7}");
        assertThat(jdbc.sql("SELECT expires_at > now() + interval '6 days' FROM invite_codes")
                .query(Boolean.class).single()).isTrue();

        register("a@example.com", twice).andExpect(status().isAccepted());
        register("b@example.com", twice).andExpect(status().isAccepted());
        register("c@example.com", twice).andExpect(status().isUnprocessableContent());

        String expired = createdCode(admin, "{\"expiresInDays\":1}");
        jdbc.sql("UPDATE invite_codes SET expires_at = now() - interval '1 minute' WHERE max_uses = 1").update();
        register("d@example.com", expired).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
    }

    @Test
    void limitsAreValidated() throws Exception {
        String admin = token("admin@example.com");

        createInvite(admin, "{\"maxUses\":0}").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='maxUses')]").exists());
        createInvite(admin, "{\"maxUses\":101}").andExpect(status().isBadRequest());
        createInvite(admin, "{\"expiresInDays\":366}").andExpect(status().isBadRequest());
        createInvite(admin, "{\"expiresInDays\":-1}").andExpect(status().isBadRequest());

        assertThat(jdbc.sql("SELECT count(*) FROM invite_codes").query(Integer.class).single()).isZero();
    }

    @Test
    void meReturnsTheSavedLanguageAndPatchChangesOnlyThat() throws Exception {
        String token = token("user@example.com");

        mvc.perform(patch("/api/v1/me").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        // role and status are not part of the request type: they must be ignored
                        .content("{\"preferredLanguage\":\"ar\",\"role\":\"ADMIN\",\"status\":\"SUSPENDED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferredLanguage").value("ar"))
                .andExpect(jsonPath("$.role").value("USER"));

        var row = jdbc.sql("SELECT preferred_language, role, status FROM users WHERE email = 'user@example.com'")
                .query().singleRow();
        assertThat(row.get("preferred_language")).isEqualTo("ar");
        assertThat(row.get("role")).isEqualTo("USER");
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                .andExpect(jsonPath("$.preferredLanguage").value("ar"));
    }

    @Test
    void invalidLanguageAndMissingTokenAreRefused() throws Exception {
        String token = token("user@example.com");

        for (String body : new String[] {"{\"preferredLanguage\":\"fr\"}", "{\"preferredLanguage\":\"\"}", "{}"}) {
            mvc.perform(patch("/api/v1/me").header("Authorization", "Bearer " + token)
                            .contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(patch("/api/v1/me").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"preferredLanguage\":\"ar\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void apiErrorsFollowTheHeaderNotTheSavedLanguage() throws Exception {
        String token = token("user@example.com");
        mvc.perform(patch("/api/v1/me").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"preferredLanguage\":\"ar\"}"));

        // Saved language is Arabic, but this page is in English: the error must be English.
        mvc.perform(post("/api/v1/auth/login").header("Accept-Language", "en")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"user@example.com\",\"password\":\"wrong wrong wrong\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(containsString("The email or password is not correct.")))
                .andExpect(content().string(not(containsString("غير صحيحة"))));
    }
}
