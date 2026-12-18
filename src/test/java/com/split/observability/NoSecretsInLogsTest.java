package com.split.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.ObjectMapper;
import com.split.editing.JobRunner;
import com.split.identity.AccountMailDispatcher;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import com.split.support.RecordingMailConfig;
import com.split.support.RecordingMailSender;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockPart;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Runs the account flows with every logger at DEBUG and checks that nothing secret reached any log line: not a password,
 * not a token, not a cookie, not an e-mail address. Every line is searched including the exception text and stack
 * trace, because a leak usually comes from an exception message.
 */
@SpringBootTest(properties = {"app.mail.provider=none",
        "app.mail.frontend-base-url=https://audio-workshop-frontend.vercel.app"})
@AutoConfigureMockMvc
@Import({PostgresTestConfig.class, RecordingMailConfig.class})
class NoSecretsInLogsTest {

    private static final String EMAIL = "secret.person@example.com";
    private static final String PASSWORD = "Very-secret-passphrase-1";
    private static final String NEW_PASSWORD = "Another-secret-passphrase-2";
    private static final String WRONG_PASSWORD = "definitely wrong passphrase";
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
    ObjectMapper json;
    @Autowired
    JobRunner runner;
    @Autowired
    StorageService storage;
    @Autowired
    PasswordEncoder encoder;

    private ListAppender<ILoggingEvent> appender;
    private Level before;

    @BeforeEach
    void capture() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("UPDATE app_settings SET value = 'OPEN' WHERE key = 'registration_mode'").update();
        mailSender.reset();
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        before = root.getLevel();
        root.setLevel(Level.DEBUG);
        appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
    }

    @AfterEach
    void release() {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        root.detachAppender(appender);
        root.setLevel(before);
    }

    private ResultActions send(String path, String body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String everythingLogged() {
        StringBuilder all = new StringBuilder();
        for (ILoggingEvent e : new ArrayList<>(appender.list)) {
            all.append(e.getFormattedMessage()).append(" [logger=").append(e.getLoggerName()).append("]").append('\n');
            all.append(e.getMDCPropertyMap()).append('\n');
            var t = e.getThrowableProxy();
            while (t != null) {
                all.append(t.getClassName()).append(": ").append(t.getMessage()).append('\n');
                t = t.getCause();
            }
        }
        return all.toString();
    }

    private String tokenFromLastMail() {
        Matcher m = TOKEN.matcher(mailSender.sent().get(mailSender.sent().size() - 1).text());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    @Test
    void noPasswordTokenCookieOrEmailAppearsInAnyLogLine() throws Exception {
        List<String> secrets = new ArrayList<>(List.of(PASSWORD, NEW_PASSWORD, WRONG_PASSWORD, EMAIL));

        // register, then the verification mail with its token
        send("/api/v1/auth/register", "{\"email\":\"%s\",\"password\":\"%s\",\"acceptTerms\":true}".formatted(EMAIL, PASSWORD))
                .andExpect(status().isAccepted());
        dispatcher.dispatchDue();
        secrets.add(tokenFromLastMail());
        send("/api/v1/auth/verify-email", "{\"token\":\"%s\"}".formatted(secrets.get(secrets.size() - 1)))
                .andExpect(status().isNoContent());

        // wrong password, then the right one
        send("/api/v1/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, WRONG_PASSWORD))
                .andExpect(status().isUnauthorized());
        var login = send("/api/v1/auth/login", "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse();
        String access = json.readTree(login.getContentAsString()).get("accessToken").asText();
        Cookie refreshCookie = login.getCookie("aw_refresh");
        secrets.add(access);
        secrets.add(refreshCookie.getValue());

        // an authenticated call, a refresh (new token), and a reuse of the old one (the worst log line)
        mvc.perform(get("/api/v1/clips").header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        var refreshed = mvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie)
                .header("X-Requested-With", "audio-workshop")).andExpect(status().isOk()).andReturn().getResponse();
        secrets.add(refreshed.getCookie("aw_refresh").getValue());
        Thread.sleep(11_000);   // past the 10 second grace window, so this is a reuse
        mvc.perform(post("/api/v1/auth/refresh").cookie(refreshCookie).header("X-Requested-With", "audio-workshop"))
                .andExpect(status().isUnauthorized());

        // a broken bearer token must not be echoed either
        mvc.perform(get("/api/v1/clips").header("Authorization", "Bearer garbage.token.value")).andExpect(status().isUnauthorized());
        secrets.add("garbage.token.value");

        // password reset: the token travels by mail only
        mailSender.reset();
        send("/api/v1/auth/password-reset/request", "{\"email\":\"%s\"}".formatted(EMAIL)).andExpect(status().isAccepted());
        dispatcher.dispatchDue();
        String resetToken = tokenFromLastMail();
        secrets.add(resetToken);
        send("/api/v1/auth/password-reset/confirm", "{\"token\":\"%s\",\"newPassword\":\"%s\"}".formatted(resetToken, NEW_PASSWORD))
                .andExpect(status().isNoContent());

        String logged = everythingLogged();
        assertThat(logged).as("the test must really have captured the application's own lines").contains("request method=");
        for (String secret : secrets) {
            List<String> offending = logged.lines().filter(l -> l.contains(secret)).toList();
            assertThat(offending).as("lines that leaked a secret (%s...)", secret.substring(0, 6)).isEmpty();
        }
    }

    private ResultActions upload(String token, String fixture, String uploadedName) throws Exception {
        byte[] bytes = Files.readAllBytes(Path.of("src/test/resources/fixtures/audio").resolve(fixture));
        MockPart part = new MockPart("file", uploadedName, bytes);
        part.getHeaders().setContentType(MediaType.APPLICATION_OCTET_STREAM);
        var request = multipart("/api/v1/clips/uploads").part(part).header("Authorization", "Bearer " + token);
        request.with(r -> {
            var spy = org.mockito.Mockito.spy(r);
            org.mockito.Mockito.doReturn((long) bytes.length + 400).when(spy).getContentLengthLong();
            return spy;
        });
        return mvc.perform(request);
    }

    /** The clip paths: upload, a rejected upload, list, detail, edit, a failed job, download and delete. */
    @Test
    void noFileNameTokenOrStoredKeyAppearsInTheLogsOfTheClipFlows() throws Exception {
        String goodName = "Confidential Diary Voice Note 7731";
        String brokenName = "Hidden Broken Recording 5520";
        String thirdName = "Missing Source Memo 8842";
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", "clips.person@example.com").param("h", encoder.encode(PASSWORD)).update();
        var login = send("/api/v1/auth/login", "{\"email\":\"clips.person@example.com\",\"password\":\"%s\"}".formatted(PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse();
        String access = json.readTree(login.getContentAsString()).get("accessToken").asText();
        List<String> secrets = new ArrayList<>(List.of(access, PASSWORD, "clips.person@example.com", goodName,
                brokenName, thirdName, login.getCookie("aw_refresh").getValue()));

        String id = json.readTree(upload(access, "tone.mp3", goodName + ".mp3").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        upload(access, "corrupt.mp3", brokenName + ".mp3");   // refused: the log of a refusal must be clean too
        String third = json.readTree(upload(access, "tone.mp3", thirdName + ".mp3").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).get("id").asText();
        mvc.perform(get("/api/v1/clips").header("Authorization", "Bearer " + access)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/clips/" + id).header("Authorization", "Bearer " + access)).andExpect(status().isOk());

        String edit = "{\"ops\":[{\"type\":\"TRIM\",\"startMs\":0,\"endMs\":1500}]}";
        mvc.perform(post("/api/v1/clips/" + id + "/edits").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isAccepted());
        runner.drain();
        awaitDone(id);
        mvc.perform(get("/api/v1/clips/" + id + "/download").header("Authorization", "Bearer " + access))
                .andExpect(status().isOk());

        // a job whose source file has vanished: the failure path logs the storage key, which must stay out of the log
        String sourceKey = jdbc.sql("SELECT source_key FROM clips WHERE id = :c::uuid").param("c", third)
                .query(String.class).single();
        secrets.add(sourceKey);
        storage.delete(sourceKey);
        mvc.perform(post("/api/v1/clips/" + third + "/edits").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content(edit)).andExpect(status().isAccepted());
        runner.drain();
        Thread.sleep(1500);

        mvc.perform(delete("/api/v1/clips/" + id).header("Authorization", "Bearer " + access)).andExpect(status().isOk());

        String logged = everythingLogged();
        assertThat(logged).as("captured the job lines").contains("job_");
        assertThat(logged).contains("request method=POST path=/api/v1/clips/{id}/edits");
        for (String secret : secrets) {
            List<String> offending = logged.lines().filter(l -> l.contains(secret)).toList();
            assertThat(offending).as("lines that leaked (%s...)", secret.substring(0, 6)).isEmpty();
        }
    }

    @Test
    void noPasswordEmailTokenOrKeyAppearsInTheLogsOfAnAccountDeletion() throws Exception {
        String title = "Private Deletion Voice Note 4410";
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", "leaving.person@example.com").param("h", encoder.encode(PASSWORD)).update();
        var login = send("/api/v1/auth/login", "{\"email\":\"leaving.person@example.com\",\"password\":\"%s\"}".formatted(PASSWORD))
                .andExpect(status().isOk()).andReturn().getResponse();
        String access = json.readTree(login.getContentAsString()).get("accessToken").asText();
        upload(access, "tone.mp3", title + ".mp3").andExpect(status().isCreated());
        String sourceKey = jdbc.sql("SELECT source_key FROM clips").query(String.class).single();
        List<String> secrets = List.of(access, PASSWORD, WRONG_PASSWORD, "leaving.person@example.com", title, sourceKey,
                login.getCookie("aw_refresh").getValue());

        mvc.perform(delete("/api/v1/me").header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"%s\"}".formatted(WRONG_PASSWORD))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/v1/me").header("Authorization", "Bearer " + access).contentType(MediaType.APPLICATION_JSON)
                .content("{\"confirmation\":\"%s\"}".formatted(PASSWORD))).andExpect(status().isNoContent());

        String logged = everythingLogged();
        assertThat(logged).as("the deletion was logged").contains("account_deletion_done");
        for (String secret : secrets) {
            List<String> offending = logged.lines().filter(l -> l.contains(secret)).toList();
            assertThat(offending).as("lines that leaked (%s...)", secret.substring(0, 6)).isEmpty();
        }
    }

    private void awaitDone(String id) throws Exception {
        for (int i = 0; i < 100; i++) {
            String state = jdbc.sql("SELECT state FROM clips WHERE id = :c::uuid").param("c", id).query(String.class).single();
            if ("DONE".equals(state)) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("the edit did not finish");
    }
}
