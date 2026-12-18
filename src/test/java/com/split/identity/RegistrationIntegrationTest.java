package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.platform.TokenHasher;
import com.split.support.PostgresTestConfig;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Registration against a real PostgreSQL: transactions, constraints and the invite race are real here. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class RegistrationIntegrationTest {

    private static final String CODE = "test-invite-code-1";
    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("DELETE FROM invite_codes").update();
        setMode("INVITE_ONLY");
    }

    private void setMode(String mode) {
        jdbc.sql("UPDATE app_settings SET value = :v WHERE key = 'registration_mode'").param("v", mode).update();
    }

    private void createInvite(String code, int maxUses) {
        jdbc.sql("INSERT INTO invite_codes (code_hash, max_uses) VALUES (:h, :m)")
                .param("h", TokenHasher.sha256Hex(InviteCodes.normalize(code))).param("m", maxUses).update();
    }

    private static String json(String email, String password, String inviteCode, boolean acceptTerms) {
        String invite = inviteCode == null ? "null" : "\"" + inviteCode + "\"";
        return "{\"email\":\"%s\",\"password\":\"%s\",\"inviteCode\":%s,\"acceptTerms\":%s}"
                .formatted(email, password, invite, acceptTerms);
    }

    private ResultActions register(String email, String inviteCode) throws Exception {
        return registerBody(json(email, PASSWORD, inviteCode, true), null);
    }

    private ResultActions registerBody(String body, String acceptLanguage) throws Exception {
        var request = post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body);
        if (acceptLanguage != null) {
            request.header("Accept-Language", acceptLanguage);
        }
        return mvc.perform(request);
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    @Test
    void validInviteCreatesAccountWithHashedPasswordConsentsAndUsedInvite() throws Exception {
        createInvite(CODE, 1);

        register("Alice@Example.com", CODE)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("VERIFICATION_PENDING"))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("hash"))));

        Map<String, Object> user = jdbc.sql("SELECT * FROM users").query().singleRow();
        assertThat((String) user.get("password_hash")).startsWith("$2").isNotEqualTo(PASSWORD);
        assertThat(user.get("email_verified_at")).isNull();
        assertThat(user.get("invite_code_id")).isNotNull();
        assertThat(user.get("preferred_language")).isEqualTo("en");
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT email FROM users").query(String.class).single()).isEqualTo("Alice@Example.com");
        // The verification mail is queued in the same transaction as the account. No token and no text are stored.
        Map<String, Object> mail = jdbc.sql("SELECT * FROM mail_outbox").query().singleRow();
        assertThat(mail.get("type")).isEqualTo("VERIFY_EMAIL");
        assertThat(mail.get("status")).isEqualTo("PENDING");
        assertThat(count("SELECT count(*) FROM email_tokens")).isZero();

        List<String> consents = jdbc.sql("SELECT document || ':' || version FROM user_consents ORDER BY document")
                .query(String.class).list();
        assertThat(consents).containsExactly("PRIVACY:2026-12-01", "TERMS:2026-12-01");
    }

    @Test
    void languageOfTheRequestIsSavedOnTheUser() throws Exception {
        createInvite(CODE, 1);

        registerBody(json("ar@example.com", PASSWORD, CODE, true), "ar").andExpect(status().isAccepted());

        String language = jdbc.sql("SELECT preferred_language FROM users").query(String.class).single();
        assertThat(language).isEqualTo("ar");
    }

    @Test
    void unknownAndUsedUpInvitesGiveTheSameAnswerAndCreateNoUser() throws Exception {
        createInvite(CODE, 1);
        register("first@example.com", CODE).andExpect(status().isAccepted());

        String usedUp = register("second@example.com", CODE)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"))
                .andReturn().getResponse().getContentAsString();
        String unknown = register("third@example.com", "no-such-code")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"))
                .andReturn().getResponse().getContentAsString();

        assertThat(strip(usedUp)).isEqualTo(strip(unknown));
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
    }

    @Test
    void missingInviteInInviteOnlyModeIsInvalid() throws Exception {
        registerBody(json("a@example.com", PASSWORD, null, true), null)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INVITE_INVALID"));
    }

    @Test
    void existingEmailGetsTheSameAnswerAsANewOneAndTheOwnerIsToldByMail() throws Exception {
        createInvite(CODE, 5);
        String fresh = register("dup@example.com", CODE).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        String repeated = register("DUP@example.com", CODE).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertThat(strip(repeated)).isEqualTo(strip(fresh));   // nothing in the answer reveals the account
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);   // the repeat did not use an invite
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'ACCOUNT_EXISTS_NOTICE'")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'VERIFY_EMAIL'")).isEqualTo(1);
    }

    @Test
    void repeatingRegistrationForAnExistingEmailDoesNotFloodTheOwner() throws Exception {
        createInvite(CODE, 50);
        register("victim@example.com", CODE).andExpect(status().isAccepted());

        for (int i = 0; i < 5; i++) {
            register("victim@example.com", CODE).andExpect(status().isAccepted());
        }

        // The cooldown (60 s) lets only the first notice through.
        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'ACCOUNT_EXISTS_NOTICE'")).isEqualTo(1);
    }

    @Test
    void wrongInviteGivesTheSameErrorWhetherOrNotTheEmailExists() throws Exception {
        createInvite(CODE, 5);
        register("known@example.com", CODE).andExpect(status().isAccepted());

        register("known@example.com", "wrong-code").andExpect(jsonPath("$.code").value("INVITE_INVALID"));
        register("new@example.com", "wrong-code").andExpect(jsonPath("$.code").value("INVITE_INVALID"));
    }

    @Test
    void weakOrInvalidInputIsRejectedPerField() throws Exception {
        createInvite(CODE, 5);
        String arabicTooLong = "Aa1!" + "x".repeat(70);   // 74 characters: over the 72-byte BCrypt limit (and otherwise strong)

        registerBody(json("not-an-email", "short", CODE, false), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='email')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')]").exists())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='acceptTerms')].code").value("validation.consent-required"))
                .andExpect(content().string(not(containsString("short"))));

        registerBody(json("long@example.com", arabicTooLong, CODE, true), "ar")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].code").value("validation.password-too-long"));

        assertThat(count("SELECT count(*) FROM users")).isZero();
    }

    @Test
    void aPasswordMissingOneOfTheFourKindsIsRefusedWithTheRuleThatFailed() throws Exception {
        createInvite(CODE, 5);
        for (String weak : new String[] {"alllowercase-1234!", "ALLUPPERCASE-1234!", "NoDigitsHere-Abc!", "NoSpecial1234Abcd"}) {
            registerBody(json("w@example.com", weak, CODE, true), null)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].code").value("validation.password-weak"));
        }
        registerBody(json("w@example.com", "alllowercase-1234!", CODE, true), "ar")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message").value(
                        "يجب أن تحتوي كلمة المرور على حرف كبير وحرف صغير ورقم ورمز خاص."));
        assertThat(count("SELECT count(*) FROM users")).isZero();
    }

    @Test
    void aPasswordMustBeEnglishLettersDigitsAndSymbols() throws Exception {
        createInvite(CODE, 5);
        for (String foreign : new String[] {"Aa1!كلمةالمرورطويلة", "Aa1!passwörd-ok", "Aa1!pass\u00A0word-x"}) {
            registerBody(json("f@example.com", foreign, CODE, true), "ar")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].code").value("validation.password-english"))
                    .andExpect(jsonPath("$.fieldErrors[?(@.field=='password')].message").value(
                            "استخدم حروفًا إنجليزية وأرقامًا ورموزًا فقط."));
        }
        assertThat(count("SELECT count(*) FROM users")).isZero();
    }

    @Test
    void closedModeRefusesEveryone() throws Exception {
        createInvite(CODE, 1);
        setMode("CLOSED");

        register("a@example.com", CODE)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("REGISTRATION_CLOSED"));
        assertThat(count("SELECT used_count FROM invite_codes")).isZero();
    }

    @Test
    void openModeNeedsNoInvite() throws Exception {
        setMode("OPEN");

        registerBody(json("open@example.com", PASSWORD, null, true), null).andExpect(status().isAccepted());

        assertThat(jdbc.sql("SELECT invite_code_id FROM users").query(Long.class).optional()).isEmpty();
    }

    @Test
    void onlyOneOfManySimultaneousRegistrationsGetsTheLastInviteUse() throws Exception {
        createInvite(CODE, 1);
        int attempts = 8;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                String email = "racer" + i + "@example.com";
                results.add(pool.submit(() -> {
                    go.await();
                    return register(email, CODE).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(s -> s == 202).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 422).hasSize(attempts - 1);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
    }

    @Test
    void sameEmailRegisteredTwiceAtOnceCreatesOneUserAndGivesBackTheInviteUse() throws Exception {
        createInvite(CODE, 2);
        int attempts = 2;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return register("same@example.com", CODE).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactly(202, 202);
        } finally {
            pool.shutdownNow();
        }
        assertThat(count("SELECT count(*) FROM users")).isEqualTo(1);
        assertThat(count("SELECT used_count FROM invite_codes")).isEqualTo(1);
    }

    /** Drops the requestId, which is different on every request. */
    private static String strip(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\",?", "");
    }
}
