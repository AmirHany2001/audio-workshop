package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.mail.MailMessage;
import com.split.support.PostgresTestConfig;
import com.split.support.RecordingMailConfig;
import com.split.support.RecordingMailSender;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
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

/** Password reset end to end against a real PostgreSQL and a recording mail sender. */
@SpringBootTest(properties = {"app.mail.provider=none",
        "app.mail.frontend-base-url=https://audio-workshop-frontend.vercel.app"})
@AutoConfigureMockMvc
@Import({PostgresTestConfig.class, RecordingMailConfig.class})
class PasswordResetIntegrationTest {

    private static final String OLD_PASSWORD = "Correct-Horse-9-Battery";
    private static final String NEW_PASSWORD = "A-brand-new-passphrase-7";
    private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountMailDispatcher dispatcher;
    @Autowired
    RecordingMailSender mailSender;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("UPDATE app_settings SET value = 'OPEN' WHERE key = 'registration_mode'").update();
        mailSender.reset();
    }

    private ResultActions send(String path, String body, String language) throws Exception {
        var request = post(path).contentType(MediaType.APPLICATION_JSON).content(body);
        if (language != null) {
            request.header("Accept-Language", language);
        }
        return mvc.perform(request);
    }

    /** Registers and verifies an account directly, then drops the mails so each test starts clean. */
    private void verifiedAccount(String email, String language) throws Exception {
        send("/api/v1/auth/register", "{\"email\":\"%s\",\"password\":\"%s\",\"acceptTerms\":true}"
                .formatted(email, OLD_PASSWORD), language).andExpect(status().isAccepted());
        jdbc.sql("UPDATE users SET email_verified_at = now() WHERE email = :e").param("e", email).update();
        jdbc.sql("DELETE FROM mail_outbox").update();
        jdbc.sql("DELETE FROM email_tokens").update();
    }

    private ResultActions login(String email, String password) throws Exception {
        return send("/api/v1/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password), null);
    }

    private ResultActions requestReset(String email) throws Exception {
        return send("/api/v1/auth/password-reset/request", "{\"email\":\"%s\"}".formatted(email), null);
    }

    private ResultActions confirm(String token, String password) throws Exception {
        return send("/api/v1/auth/password-reset/confirm",
                "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(token, password), null);
    }

    /** Requests a reset and returns the token from the mail that the dispatcher sends. */
    private String resetTokenFor(String email) throws Exception {
        mailSender.reset();
        requestReset(email).andExpect(status().isAccepted());
        dispatcher.dispatchDue();
        assertThat(mailSender.sent()).hasSize(1);
        Matcher matcher = TOKEN.matcher(mailSender.sent().get(0).text());
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    @Test
    void fullFlowChangesThePasswordAndSignsOutEveryDevice() throws Exception {
        verifiedAccount("reset@example.com", null);
        Cookie oldSession = login("reset@example.com", OLD_PASSWORD).andExpect(status().isOk())
                .andReturn().getResponse().getCookie("aw_refresh");
        assertThat(oldSession).isNotNull();

        String token = resetTokenFor("reset@example.com");
        MailMessage mail = mailSender.sent().get(0);
        assertThat(mail.subject()).isEqualTo("Reset your password");
        assertThat(mail.text()).contains("https://audio-workshop-frontend.vercel.app/reset-password#token=");

        confirm(token, NEW_PASSWORD).andExpect(status().isNoContent());

        login("reset@example.com", OLD_PASSWORD).andExpect(status().isUnauthorized());
        login("reset@example.com", NEW_PASSWORD).andExpect(status().isOk());
        // The session that existed before the reset is dead.
        mvc.perform(post("/api/v1/auth/refresh").cookie(oldSession).header("X-Requested-With", "audio-workshop"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void knownAndUnknownEmailsGetTheSameAnswerAndOnlyTheKnownOneQueuesMail() throws Exception {
        verifiedAccount("known@example.com", null);

        String known = requestReset("known@example.com").andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        String unknown = requestReset("nobody@example.com").andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();

        assertThat(unknown).isEqualTo(known);
        assertThat(count("SELECT count(*) FROM mail_outbox WHERE type = 'RESET_PASSWORD'")).isEqualTo(1);
    }

    @Test
    void repeatedRequestsDoNotFloodTheOwner() throws Exception {
        verifiedAccount("flood@example.com", null);

        for (int i = 0; i < 5; i++) {
            requestReset("flood@example.com").andExpect(status().isAccepted());
        }

        assertThat(count("SELECT count(*) FROM mail_outbox")).isEqualTo(1);
    }

    @Test
    void aTokenWorksOnlyOnceAndUnknownOrExpiredOnesGiveTheSameAnswer() throws Exception {
        verifiedAccount("once@example.com", null);
        String token = resetTokenFor("once@example.com");
        confirm(token, NEW_PASSWORD).andExpect(status().isNoContent());

        confirm(token, "Another-long-passphrase-3").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));
        confirm("not-a-real-token", NEW_PASSWORD).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));

        jdbc.sql("UPDATE mail_outbox SET created_at = now() - interval '5 minutes'").update();
        String second = resetTokenFor("once@example.com");
        jdbc.sql("UPDATE email_tokens SET expires_at = now() - interval '1 minute' WHERE used_at IS NULL").update();
        confirm(second, NEW_PASSWORD).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));
    }

    @Test
    void weakPasswordIsRejectedAndTheTokenIsNotBurned() throws Exception {
        verifiedAccount("weak@example.com", null);
        String token = resetTokenFor("weak@example.com");

        confirm(token, "short").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='newPassword')]").exists());
        confirm(token, "Aa1!" + "x".repeat(70)).andExpect(status().isBadRequest());   // 74 characters: over the BCrypt limit
        confirm(token, "Aa1!كلمةالمرور-طويلة").andExpect(status().isBadRequest())   // not English
                .andExpect(jsonPath("$.fieldErrors[?(@.field=='newPassword')].code").value("validation.password-english"));

        confirm(token, NEW_PASSWORD).andExpect(status().isNoContent());
        login("weak@example.com", OLD_PASSWORD).andExpect(status().isUnauthorized());
    }

    @Test
    void resetUnlocksALockedAccountAndVerifiesAnUnverifiedOne() throws Exception {
        verifiedAccount("locked@example.com", null);
        jdbc.sql("UPDATE users SET email_verified_at = NULL, failed_login_count = 5, "
                + "locked_until = now() + interval '15 minutes'").update();
        login("locked@example.com", OLD_PASSWORD).andExpect(status().isTooManyRequests());

        confirm(resetTokenFor("locked@example.com"), NEW_PASSWORD).andExpect(status().isNoContent());

        var row = jdbc.sql("SELECT failed_login_count, locked_until, email_verified_at FROM users")
                .query().singleRow();
        assertThat(row.get("failed_login_count")).isEqualTo(0);
        assertThat(row.get("locked_until")).isNull();
        assertThat(row.get("email_verified_at")).isNotNull();
        login("locked@example.com", NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void anAccountWithoutAPasswordGetsOne() throws Exception {
        jdbc.sql("INSERT INTO users (email, google_sub, email_verified_at) VALUES ('g@example.com', 'sub-g', now())")
                .update();
        login("g@example.com", NEW_PASSWORD).andExpect(status().isUnauthorized());

        confirm(resetTokenFor("g@example.com"), NEW_PASSWORD).andExpect(status().isNoContent());

        login("g@example.com", NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void aVerificationTokenCannotResetAPassword() throws Exception {
        send("/api/v1/auth/register", "{\"email\":\"mix@example.com\",\"password\":\"%s\",\"acceptTerms\":true}"
                .formatted(OLD_PASSWORD), null).andExpect(status().isAccepted());
        dispatcher.dispatchDue();
        Matcher matcher = TOKEN.matcher(mailSender.sent().get(0).text());
        assertThat(matcher.find()).isTrue();

        confirm(matcher.group(1), NEW_PASSWORD).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("RESET_TOKEN_INVALID"));
        login("mix@example.com", OLD_PASSWORD).andExpect(status().isForbidden());   // still unverified, same password
    }

    @Test
    void aNewLinkReplacesTheOldOne() throws Exception {
        verifiedAccount("newer@example.com", null);
        String first = resetTokenFor("newer@example.com");
        jdbc.sql("UPDATE mail_outbox SET created_at = now() - interval '5 minutes'").update();
        String second = resetTokenFor("newer@example.com");

        confirm(first, NEW_PASSWORD).andExpect(status().isUnprocessableContent());
        confirm(second, NEW_PASSWORD).andExpect(status().isNoContent());
    }

    @Test
    void mailIsWrittenInTheAccountLanguage() throws Exception {
        verifiedAccount("arabic@example.com", "ar");

        resetTokenFor("arabic@example.com");

        assertThat(mailSender.sent().get(0).subject()).isEqualTo("إعادة تعيين كلمة المرور");
    }

    @Test
    void simultaneousConfirmsWithTheSameTokenSucceedOnlyOnce() throws Exception {
        verifiedAccount("race@example.com", null);
        String token = resetTokenFor("race@example.com");
        int attempts = 6;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < attempts; i++) {
                String password = "Racing-passphrase-" + i + "!";
                results.add(pool.submit(() -> {
                    go.await();
                    return confirm(token, password).andReturn().getResponse().getStatus();
                }));
            }
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
            assertThat(statuses).filteredOn(s -> s == 204).hasSize(1);
            assertThat(statuses).filteredOn(s -> s == 422).hasSize(attempts - 1);
        } finally {
            pool.shutdownNow();
        }
    }
}
