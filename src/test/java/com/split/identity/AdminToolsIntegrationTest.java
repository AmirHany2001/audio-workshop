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

/** The admin tools (S1-30): the account list, password-reset mail, timed suspension, bans, deletion, invites, audit. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AdminToolsIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    HousekeepingJob housekeeping;

    long adminId;
    long aliceId;
    String admin;

    @BeforeEach
    void clean() throws Exception {
        jdbc.sql("DELETE FROM mail_outbox").update();
        jdbc.sql("DELETE FROM admin_audit_log").update();
        jdbc.sql("DELETE FROM banned_emails").update();
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM invite_codes").update();
        jdbc.sql("UPDATE app_settings SET value = 'INVITE_ONLY' WHERE key = 'registration_mode'").update();
        adminId = user("admin@example.com", "ADMIN", true);
        aliceId = user("alice@example.com", "USER", true);
        admin = token("admin@example.com");
    }

    private long user(String email, String role, boolean verified) {
        return jdbc.sql("""
                        INSERT INTO users (email, password_hash, role, email_verified_at)
                        VALUES (:e, :h, :r, CASE WHEN :v THEN now() END) RETURNING id
                        """)
                .param("e", email).param("h", encoder.encode(PASSWORD)).param("r", role).param("v", verified)
                .query(Long.class).single();
    }

    private MvcResult login(String email) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD))).andReturn();
    }

    private String token(String email) throws Exception {
        return JsonMapper.builder().build().readTree(login(email).getResponse().getContentAsString())
                .get("accessToken").asString();
    }

    private ResultActions as(String token, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder r)
            throws Exception {
        return mvc.perform(token == null ? r : r.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions adminPost(String path, String body) throws Exception {
        return as(admin, post("/api/v1/admin" + path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private long count(String sql) {
        return jdbc.sql(sql).query(Long.class).single();
    }

    // ---- who may use it, and what the list shows -------------------------------------------------------------

    @Test
    void onlyTheAdminMayUseTheTools() throws Exception {
        as(null, get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
        as(token("alice@example.com"), get("/api/v1/admin/users")).andExpect(status().isForbidden());
        as(token("alice@example.com"), get("/api/v1/admin/audit")).andExpect(status().isForbidden());
        as(admin, get("/api/v1/admin/users")).andExpect(status().isOk());
    }

    @Test
    void theListShowsCountsAndSizesButNeverPasswordsOrClipTitles() throws Exception {
        jdbc.sql("""
                        INSERT INTO clips (owner_id, title, original_filename, state, quota_bytes)
                        VALUES (:o, 'my secret song', 'x.wav', 'UPLOADED', 1500), (:o, 'another', 'y.wav', 'UPLOADED', 500),
                               (:o, 'gone', 'z.wav', 'DELETED', 0)
                        """).param("o", aliceId).update();

        String body = as(admin, get("/api/v1/admin/users")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.items[?(@.email=='alice@example.com')].clipCount").value(2))
                .andExpect(jsonPath("$.items[?(@.email=='alice@example.com')].usedBytes").value(2000))
                .andExpect(jsonPath("$.items[?(@.email=='alice@example.com')].hasPassword").value(true))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("password_hash", "passwordHash", "$2a$", "$2b$", "secret song", "another");
    }

    @Test
    void searchMatchesTheEmailAndTreatsWildcardsAsPlainText() throws Exception {
        user("bob_x@example.com", "USER", true);
        user("bobzx@example.com", "USER", true);

        as(admin, get("/api/v1/admin/users").param("q", "ALICE")).andExpect(jsonPath("$.total").value(1));
        as(admin, get("/api/v1/admin/users").param("q", "bob_x")).andExpect(jsonPath("$.total").value(1));
        as(admin, get("/api/v1/admin/users").param("q", "%")).andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void theListIsPaged() throws Exception {
        as(admin, get("/api/v1/admin/users").param("size", "1").param("page", "1"))
                .andExpect(jsonPath("$.items.length()").value(1)).andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.page").value(1));
    }

    // ---- reset and verification mails ------------------------------------------------------------------------

    @Test
    void thePasswordResetMailIsQueuedOnceAndNeverSetsAPassword() throws Exception {
        String before = jdbc.sql("SELECT password_hash FROM users WHERE id = :i").param("i", aliceId)
                .query(String.class).single();

        adminPost("/users/" + aliceId + "/password-reset", "{}").andExpect(status().isNoContent());
        adminPost("/users/" + aliceId + "/password-reset", "{}").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("MAIL_RECENTLY_SENT"));

        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'RESET_PASSWORD' AND user_id = " + aliceId))
                .isEqualTo(1);
        assertThat(jdbc.sql("SELECT password_hash FROM users WHERE id = :i").param("i", aliceId)
                .query(String.class).single()).isEqualTo(before);
        assertThat(count("SELECT count(*) FROM admin_audit_log WHERE action = 'PASSWORD_RESET_MAIL'")).isEqualTo(1);
    }

    @Test
    void theVerificationMailGoesOnlyToAnUnconfirmedAddress() throws Exception {
        long carol = user("carol@example.com", "USER", false);

        adminPost("/users/" + aliceId + "/verification-email", "{}").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_VERIFIED"));
        adminPost("/users/" + carol + "/verification-email", "{}").andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'VERIFY_EMAIL' AND user_id = " + carol))
                .isEqualTo(1);
    }

    @Test
    void anAdminIsNeverATarget_andNeitherIsAnUnknownAccount() throws Exception {
        adminPost("/users/" + adminId + "/password-reset", "{}").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_TARGET_FORBIDDEN"));
        adminPost("/users/" + adminId + "/suspend", "{\"days\":3}").andExpect(status().isForbidden());
        adminPost("/bans", "{\"email\":\"admin@example.com\"}").andExpect(status().isForbidden());
        as(admin, delete("/api/v1/admin/users/" + adminId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmEmail\":\"admin@example.com\"}")).andExpect(status().isForbidden());
        adminPost("/users/999999/password-reset", "{}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("USER_NOT_FOUND"));
        assertThat(count("SELECT count(*) FROM users WHERE id = " + adminId)).isEqualTo(1);
    }

    // ---- suspension ------------------------------------------------------------------------------------------

    @Test
    void aSuspensionSignsThePersonOutAtOnceAndBlocksSignInUntilItEnds() throws Exception {
        MvcResult session = login("alice@example.com");
        String cookie = session.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        cookie = cookie.substring("aw_refresh=".length(), cookie.indexOf(';'));

        adminPost("/users/" + aliceId + "/suspend", "{\"days\":30,\"reason\":\"spam\"}")
                .andExpect(status().isNoContent());
        // Every session is revoked in the database, so the old cookie stays dead after the suspension ends too.
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL AND user_id = " + aliceId)).isZero();

        mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "audio-workshop")
                .cookie(new Cookie("aw_refresh", cookie))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
        as(admin, get("/api/v1/admin/users").param("q", "alice"))
                .andExpect(jsonPath("$.items[0].status").value("SUSPENDED"))
                .andExpect(jsonPath("$.items[0].suspendedUntil").isNotEmpty());
        assertThat(jdbc.sql("SELECT reason FROM admin_audit_log WHERE action = 'SUSPEND'").query(String.class).single())
                .isEqualTo("30 days: spam");
    }

    @Test
    void liftingASuspensionEarlyLetsThePersonBackIn() throws Exception {
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":30}").andExpect(status().isNoContent());
        adminPost("/users/" + aliceId + "/unsuspend", "{}").andExpect(status().isNoContent());

        assertThat(login("alice@example.com").getResponse().getStatus()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM admin_audit_log WHERE action = 'UNSUSPEND'")).isEqualTo(1);
    }

    @Test
    void aSuspensionThatRanOutEndsByItselfAtTheNextSignIn() throws Exception {
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":1}").andExpect(status().isNoContent());
        jdbc.sql("UPDATE users SET suspended_until = now() - interval '1 minute' WHERE id = :i")
                .param("i", aliceId).update();

        as(admin, get("/api/v1/admin/users").param("q", "alice"))
                .andExpect(jsonPath("$.items[0].status").value("ACTIVE"));
        assertThat(login("alice@example.com").getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.sql("SELECT status FROM users WHERE id = :i").param("i", aliceId).query(String.class).single())
                .isEqualTo("ACTIVE");
    }

    @Test
    void housekeepingWritesDownASuspensionThatRanOut() throws Exception {
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":1}").andExpect(status().isNoContent());
        jdbc.sql("UPDATE users SET suspended_until = now() - interval '1 minute' WHERE id = :i")
                .param("i", aliceId).update();

        housekeeping.run();

        assertThat(jdbc.sql("SELECT status FROM users WHERE id = :i").param("i", aliceId).query(String.class).single())
                .isEqualTo("ACTIVE");
    }

    @Test
    void aSuspensionNeedsBetweenOneAndAYearOfDays() throws Exception {
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":0}").andExpect(status().isBadRequest());
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":366}").andExpect(status().isBadRequest());
        adminPost("/users/" + aliceId + "/suspend", "{}").andExpect(status().isBadRequest());
    }

    // ---- ban -------------------------------------------------------------------------------------------------

    @Test
    void aBanClosesTheAccountAndSignsItOutEverywhere() throws Exception {
        MvcResult session = login("alice@example.com");
        String cookie = session.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        cookie = cookie.substring("aw_refresh=".length(), cookie.indexOf(';'));

        adminPost("/bans", "{\"email\":\"Alice@Example.com\",\"reason\":\"abuse\"}").andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM refresh_tokens WHERE revoked_at IS NULL AND user_id = " + aliceId)).isZero();

        mvc.perform(post("/api/v1/auth/refresh").header("X-Requested-With", "audio-workshop")
                .cookie(new Cookie("aw_refresh", cookie))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"));
        as(admin, get("/api/v1/admin/bans")).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].reason").value("abuse"));
    }

    @Test
    void aBannedAddressCannotRegisterEvenAfterItsAccountIsDeleted_andItsInviteIsNotUsedUp() throws Exception {
        String code = createdInvite("{\"maxUses\":1}");
        adminPost("/bans", "{\"email\":\"alice@example.com\"}").andExpect(status().isNoContent());
        as(admin, delete("/api/v1/admin/users/" + aliceId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmEmail\":\"alice@example.com\"}")).andExpect(status().isNoContent());
        assertThat(count("SELECT count(*) FROM users WHERE id = " + aliceId)).isZero();

        register("Alice@example.com", code).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_BANNED"));

        assertThat(count("SELECT used_count FROM invite_codes")).isZero();
        assertThat(count("SELECT count(*) FROM banned_emails")).isEqualTo(1);
    }

    @Test
    void anAddressWithNoAccountCanBeBannedInAdvance() throws Exception {
        String code = createdInvite("{\"maxUses\":1}");
        adminPost("/bans", "{\"email\":\"nobody@example.com\"}").andExpect(status().isNoContent());

        register("nobody@example.com", code).andExpect(status().isForbidden());
    }

    @Test
    void liftingTheBanOpensTheClosedAccountAgainAndAllowsSignUp() throws Exception {
        adminPost("/bans", "{\"email\":\"alice@example.com\"}").andExpect(status().isNoContent());
        long banId = count("SELECT id FROM banned_emails");

        adminPost("/bans/" + banId + "/remove", "{}").andExpect(status().isNoContent());

        assertThat(login("alice@example.com").getResponse().getStatus()).isEqualTo(200);
        assertThat(count("SELECT count(*) FROM banned_emails")).isZero();
        adminPost("/bans/" + banId + "/remove", "{}").andExpect(status().isNotFound());
        assertThat(count("SELECT count(*) FROM admin_audit_log WHERE action IN ('BAN','UNBAN')")).isEqualTo(2);
    }

    @Test
    void banningTwiceKeepsOneEntry() throws Exception {
        adminPost("/bans", "{\"email\":\"alice@example.com\"}").andExpect(status().isNoContent());
        adminPost("/bans", "{\"email\":\"ALICE@example.com\"}").andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM banned_emails")).isEqualTo(1);
    }

    // ---- delete ----------------------------------------------------------------------------------------------

    @Test
    void deletingNeedsTheEmailTypedAgainAndLeavesAnAuditLineWithTheEmail() throws Exception {
        as(admin, delete("/api/v1/admin/users/" + aliceId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmEmail\":\"wrong@example.com\"}")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DELETE_CONFIRMATION_INVALID"));
        assertThat(count("SELECT count(*) FROM users WHERE id = " + aliceId)).isEqualTo(1);

        as(admin, delete("/api/v1/admin/users/" + aliceId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmEmail\":\"ALICE@example.com\",\"reason\":\"asked by e-mail\"}"))
                .andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM users WHERE id = " + aliceId)).isZero();
        assertThat(jdbc.sql("SELECT target_email FROM admin_audit_log WHERE action = 'DELETE'")
                .query(String.class).single()).isEqualTo("alice@example.com");
    }

    // ---- invite codes ----------------------------------------------------------------------------------------

    private String createdInvite(String body) throws Exception {
        String response = adminPost("/invite-codes", body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(response).get("code").asString();
    }

    private ResultActions register(String email, String code) throws Exception {
        return mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\",\"inviteCode\":\"%s\",\"acceptTerms\":true}"
                        .formatted(email, PASSWORD, code)));
    }

    @Test
    void theInviteListShowsNoteStateAndWhoUsedEachCode_andRevokingStopsIt() throws Exception {
        String code = createdInvite("{\"maxUses\":2,\"note\":\"for Ahmed\"}");
        register("ahmed@example.com", code).andExpect(status().isAccepted());

        as(admin, get("/api/v1/admin/invite-codes")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].note").value("for Ahmed")).andExpect(jsonPath("$[0].state").value("ACTIVE"))
                .andExpect(jsonPath("$[0].usedCount").value(1))
                .andExpect(jsonPath("$[0].usedBy[0]").value("ahmed@example.com"));

        long id = count("SELECT id FROM invite_codes");
        adminPost("/invite-codes/" + id + "/revoke", "{}").andExpect(status().isNoContent());

        as(admin, get("/api/v1/admin/invite-codes")).andExpect(jsonPath("$[0].state").value("REVOKED"));
        register("late@example.com", code).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        adminPost("/invite-codes/999999/revoke", "{}").andExpect(status().isNotFound());
    }

    @Test
    void theInviteListNeverContainsTheCodeItself() throws Exception {
        String code = createdInvite("{\"note\":\"x\"}");

        String body = as(admin, get("/api/v1/admin/invite-codes")).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(code).doesNotContain(InviteCodes.normalize(code));
    }

    // ---- audit -----------------------------------------------------------------------------------------------

    @Test
    void theAuditLogListsEveryActionNewestFirstWithTheAdminAndNeverASecret() throws Exception {
        adminPost("/users/" + aliceId + "/suspend", "{\"days\":2,\"reason\":\"first\"}").andExpect(status().isNoContent());
        adminPost("/users/" + aliceId + "/unsuspend", "{}").andExpect(status().isNoContent());
        createdInvite("{}");

        String body = as(admin, get("/api/v1/admin/audit")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.items[0].action").value("INVITE_CREATE"))
                .andExpect(jsonPath("$.items[1].action").value("UNSUSPEND"))
                .andExpect(jsonPath("$.items[2].action").value("SUSPEND"))
                .andExpect(jsonPath("$.items[2].adminEmail").value("admin@example.com"))
                .andExpect(jsonPath("$.items[2].targetEmail").value("alice@example.com"))
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain(PASSWORD).doesNotContain("$2a$");
    }

    // ---- limits of one account -------------------------------------------------------------------------------

    @Test
    void theAdminGivesOneAccountItsOwnLimitsAndCanTakeThemAway() throws Exception {
        adminPost("/users/" + aliceId + "/limits", "{\"maxClips\":50,\"maxStorageMb\":500,\"dailySplits\":0,\"dailyChars\":2000,\"dailyMelodies\":2}")
                .andExpect(status().isNoContent());

        as(admin, get("/api/v1/admin/users").param("q", "alice"))
                .andExpect(jsonPath("$.items[0].maxClipsOverride").value(50))
                .andExpect(jsonPath("$.items[0].maxStorageMbOverride").value(500))
                .andExpect(jsonPath("$.items[0].dailySplitsOverride").value(0))
                .andExpect(jsonPath("$.items[0].dailyCharsOverride").value(2000))
                .andExpect(jsonPath("$.defaults.dailyChars").value(10000))
                .andExpect(jsonPath("$.items[0].dailyMelodiesOverride").value(2))
                .andExpect(jsonPath("$.defaults.dailyMelodies").value(5))
                .andExpect(jsonPath("$.defaults.maxClips").value(10))
                .andExpect(jsonPath("$.defaults.dailySplits").value(5));
        // the person's own screen shows the new numbers (the clip feature reads the same columns)
        as(token("alice@example.com"), get("/api/v1/clips"))
                .andExpect(jsonPath("$.quota.clipsMax").value(50))
                .andExpect(jsonPath("$.quota.bytesMax").value(500L * 1024 * 1024));

        adminPost("/users/" + aliceId + "/limits", "{}").andExpect(status().isNoContent());

        assertThat(count("SELECT count(*) FROM users WHERE max_clips_override IS NOT NULL "
                + "OR max_bytes_override IS NOT NULL OR daily_splits_override IS NOT NULL "
                + "OR daily_chars_override IS NOT NULL "
                + "OR daily_melodies_override IS NOT NULL")).isZero();
        assertThat(count("SELECT count(*) FROM admin_audit_log WHERE action = 'LIMITS'")).isEqualTo(2);
    }

    @Test
    void limitsOutOfRangeAreRefusedAndOnlyTheAdminMaySetThem() throws Exception {
        adminPost("/users/" + aliceId + "/limits", "{\"maxStorageMb\":29}").andExpect(status().isBadRequest());
        adminPost("/users/" + aliceId + "/limits", "{\"dailySplits\":101}").andExpect(status().isBadRequest());
        adminPost("/users/999999/limits", "{}").andExpect(status().isNotFound());
        as(token("alice@example.com"), post("/api/v1/admin/users/" + aliceId + "/limits")
                .contentType(MediaType.APPLICATION_JSON).content("{\"maxClips\":999}"))
                .andExpect(status().isForbidden());
        adminPost("/users/" + adminId + "/limits", "{\"dailySplits\":20}").andExpect(status().isNoContent());
    }
}
