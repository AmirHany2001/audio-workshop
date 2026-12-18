package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.mail.MailMessage;
import com.split.mail.MailSendException;
import com.split.support.PostgresTestConfig;
import com.split.support.RecordingMailConfig;
import com.split.support.RecordingMailSender;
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

/** Verification, resend, the outbox and its dispatcher, against a real PostgreSQL and a recording mail sender. */
@SpringBootTest(properties = {"app.mail.provider=none",
        "app.mail.frontend-base-url=https://audio-workshop-frontend.vercel.app/"})   // trailing slash on purpose
@AutoConfigureMockMvc
@Import({PostgresTestConfig.class, RecordingMailConfig.class})
class EmailVerificationIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final Pattern TOKEN = Pattern.compile("#token=([A-Za-z0-9_-]+)");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    AccountMailDispatcher dispatcher;
    @Autowired
    RecordingMailSender mailSender;
    @Autowired
    HousekeepingJob housekeeping;

    @BeforeEach
    void clean() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();   // outbox rows and e-mail tokens go with them (CASCADE)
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

    private void register(String email, String language) throws Exception {
        send("/api/v1/auth/register", "{\"email\":\"%s\",\"password\":\"%s\",\"acceptTerms\":true}"
                .formatted(email, PASSWORD), language).andExpect(status().isAccepted());
    }

    private ResultActions login(String email, String password) throws Exception {
        return send("/api/v1/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password), null);
    }

    private ResultActions verify(String token) throws Exception {
        return send("/api/v1/auth/verify-email", "{\"token\":\"%s\"}".formatted(token), null);
    }

    private ResultActions resend(String email) throws Exception {
        return send("/api/v1/auth/verify-email/resend", "{\"email\":\"%s\"}".formatted(email), null);
    }

    private static String tokenIn(MailMessage mail) {
        Matcher matcher = TOKEN.matcher(mail.text());
        assertThat(matcher.find()).as("link in mail").isTrue();
        return matcher.group(1);
    }

    private int count(String sql) {
        return jdbc.sql(sql).query(Integer.class).single();
    }

    /** Makes the cooldown (60 s) pass without waiting. */
    private void ageOutbox() {
        jdbc.sql("UPDATE mail_outbox SET created_at = now() - interval '5 minutes'").update();
    }

    @Test
    void fullFlowRegisterSendVerifyThenLogin() throws Exception {
        register("flow@example.com", null);

        assertThat(dispatcher.dispatchDue()).isEqualTo(1);

        assertThat(mailSender.sent()).hasSize(1);
        MailMessage mail = mailSender.sent().get(0);
        assertThat(mail.to()).isEqualTo("flow@example.com");
        assertThat(mail.subject()).isEqualTo("Confirm your e-mail address");
        // The link is built from configuration and the token sits in the fragment (never sent to a server).
        assertThat(mail.text()).contains("https://audio-workshop-frontend.vercel.app/verify-email#token=");
        assertThat(jdbc.sql("SELECT status FROM mail_outbox").query(String.class).single()).isEqualTo("SENT");

        String token = tokenIn(mail);
        // Only the hash is stored, never the token.
        assertThat(count("SELECT count(*) FROM email_tokens WHERE token_hash = '" + token + "'")).isZero();

        login("flow@example.com", PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMAIL_NOT_VERIFIED"));

        verify(token).andExpect(status().isNoContent());

        login("flow@example.com", PASSWORD).andExpect(status().isOk());
        assertThat(count("SELECT count(*) FROM users WHERE email_verified_at IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void aTokenWorksOnlyOnce() throws Exception {
        register("once@example.com", null);
        dispatcher.dispatchDue();
        String token = tokenIn(mailSender.sent().get(0));

        verify(token).andExpect(status().isNoContent());

        verify(token).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMAIL_TOKEN_INVALID"));
    }

    @Test
    void unknownAndExpiredTokensGiveTheSameAnswer() throws Exception {
        register("exp@example.com", null);
        dispatcher.dispatchDue();
        String token = tokenIn(mailSender.sent().get(0));
        jdbc.sql("UPDATE email_tokens SET expires_at = now() - interval '1 minute'").update();

        verify(token).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMAIL_TOKEN_INVALID"));
        verify("not-a-real-token").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EMAIL_TOKEN_INVALID"));
        assertThat(count("SELECT count(*) FROM users WHERE email_verified_at IS NOT NULL")).isZero();
    }

    @Test
    void wrongPasswordOnAnUnverifiedAccountDoesNotRevealItsState() throws Exception {
        register("quiet@example.com", null);

        login("quiet@example.com", "wrong password here").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void resendIsNeutralAndRespectsTheCooldown() throws Exception {
        register("again@example.com", null);
        dispatcher.dispatchDue();
        String firstToken = tokenIn(mailSender.sent().get(0));

        // Inside the cooldown: same 202, but no new mail is queued.
        resend("again@example.com").andExpect(status().isAccepted());
        assertThat(count("SELECT count(*) FROM mail_outbox")).isEqualTo(1);

        ageOutbox();
        resend("again@example.com").andExpect(status().isAccepted());
        assertThat(count("SELECT count(*) FROM mail_outbox")).isEqualTo(2);
        dispatcher.dispatchDue();
        assertThat(mailSender.sent()).hasSize(2);

        // A new link replaces the old one.
        verify(firstToken).andExpect(status().isUnprocessableContent());
        verify(tokenIn(mailSender.sent().get(1))).andExpect(status().isNoContent());
    }

    @Test
    void resendForUnknownOrVerifiedAddressLooksTheSameAndQueuesNothing() throws Exception {
        resend("nobody@example.com").andExpect(status().isAccepted());

        register("done@example.com", null);
        dispatcher.dispatchDue();
        verify(tokenIn(mailSender.sent().get(0))).andExpect(status().isNoContent());
        ageOutbox();
        resend("done@example.com").andExpect(status().isAccepted());

        assertThat(count("SELECT count(*) FROM mail_outbox")).isEqualTo(1);
    }

    @Test
    void mailIsWrittenInTheLanguageSavedOnTheAccount() throws Exception {
        register("arabic@example.com", "ar");

        dispatcher.dispatchDue();

        MailMessage mail = mailSender.sent().get(0);
        assertThat(mail.subject()).isEqualTo("أكّد بريدك الإلكتروني");
        assertThat(mail.text()).contains("#token=");
    }

    @Test
    void existingAccountOwnerGetsAnoticeWithALoginLinkAndNoToken() throws Exception {
        register("owner@example.com", null);
        dispatcher.dispatchDue();
        mailSender.reset();
        ageOutbox();

        register("owner@example.com", null);   // someone else tries the same address
        dispatcher.dispatchDue();

        assertThat(mailSender.sent()).hasSize(1);
        MailMessage notice = mailSender.sent().get(0);
        assertThat(notice.to()).isEqualTo("owner@example.com");
        assertThat(notice.text()).contains("https://audio-workshop-frontend.vercel.app/login").doesNotContain("token");
    }

    @Test
    void temporaryFailureIsRetriedLaterAndThenSent() throws Exception {
        register("retry@example.com", null);
        mailSender.failWith(new MailSendException("Resend answered 503", true, null));

        assertThat(dispatcher.dispatchDue()).isZero();

        var row = jdbc.sql("SELECT status, attempts, last_error, next_attempt_at > now() AS later FROM mail_outbox")
                .query().singleRow();
        assertThat(row.get("status")).isEqualTo("PENDING");
        assertThat(row.get("attempts")).isEqualTo(1);
        assertThat(row.get("last_error")).isEqualTo("Resend answered 503");
        assertThat(row.get("later")).isEqualTo(true);   // backed off: not taken again at once
        assertThat(dispatcher.dispatchDue()).isZero();   // nothing is due yet

        mailSender.reset();
        jdbc.sql("UPDATE mail_outbox SET next_attempt_at = now() - interval '1 second'").update();
        assertThat(dispatcher.dispatchDue()).isEqualTo(1);
        assertThat(jdbc.sql("SELECT status FROM mail_outbox").query(String.class).single()).isEqualTo("SENT");
    }

    @Test
    void permanentFailureClosesTheRowAtOnce() throws Exception {
        register("bad@example.com", null);
        mailSender.failWith(new MailSendException("Resend answered 422", false, null));

        dispatcher.dispatchDue();

        assertThat(jdbc.sql("SELECT status FROM mail_outbox").query(String.class).single()).isEqualTo("FAILED");
        mailSender.reset();
        assertThat(dispatcher.dispatchDue()).isZero();   // FAILED rows are not taken again
    }

    @Test
    void lastAllowedAttemptEndsAsFailed() throws Exception {
        register("last@example.com", null);
        jdbc.sql("UPDATE mail_outbox SET attempts = 4").update();   // the next claim is attempt 5
        mailSender.failWith(new MailSendException("Resend answered 503", true, null));

        dispatcher.dispatchDue();

        assertThat(jdbc.sql("SELECT status FROM mail_outbox").query(String.class).single()).isEqualTo("FAILED");
    }

    @Test
    void verifyMailForAnAlreadyVerifiedAccountIsDroppedWithoutSending() throws Exception {
        register("early@example.com", null);
        jdbc.sql("UPDATE users SET email_verified_at = now()").update();

        dispatcher.dispatchDue();

        assertThat(mailSender.sent()).isEmpty();
        assertThat(jdbc.sql("SELECT status FROM mail_outbox").query(String.class).single()).isEqualTo("SENT");
        assertThat(count("SELECT count(*) FROM email_tokens")).isZero();
    }

    @Test
    void workersRunningTogetherSendEachMailExactlyOnce() throws Exception {
        for (int i = 0; i < 6; i++) {
            register("many" + i + "@example.com", null);
        }
        int workers = 4;
        ExecutorService pool = Executors.newFixedThreadPool(workers);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Integer>> results = new ArrayList<>();
        try {
            for (int i = 0; i < workers; i++) {
                results.add(pool.submit(() -> {
                    go.await();
                    return dispatcher.dispatchDue();
                }));
            }
            go.countDown();
            int total = 0;
            for (Future<Integer> result : results) {
                total += result.get();
            }
            assertThat(total).isEqualTo(6);
        } finally {
            pool.shutdownNow();
        }
        assertThat(mailSender.sent()).extracting(MailMessage::to).doesNotHaveDuplicates().hasSize(6);
    }

    @Test
    void housekeepingRemovesOldFinishedRowsButKeepsRecentAndPendingOnes() throws Exception {
        register("old@example.com", null);
        register("new@example.com", null);
        dispatcher.dispatchDue();
        register("pending@example.com", null);
        jdbc.sql("""
                UPDATE mail_outbox SET created_at = now() - interval '30 days'
                 WHERE user_id = (SELECT id FROM users WHERE email = 'old@example.com')
                """).update();
        jdbc.sql("UPDATE email_tokens SET expires_at = now() - interval '30 days' WHERE user_id = "
                + "(SELECT id FROM users WHERE email = 'old@example.com')").update();

        housekeeping.run();

        assertThat(count("SELECT count(*) FROM mail_outbox")).isEqualTo(2);   // old one gone, new + pending stay
        assertThat(count("SELECT count(*) FROM email_tokens")).isEqualTo(1);
    }
}
