package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.storage.StorageException;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** DELETE /me against a real PostgreSQL and the real (local disk) storage: files first, then the row, others untouched. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AccountDeletionIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    @MockitoSpyBean
    StorageService storage;
    @Autowired
    AccessTokenService accessTokens;
    @Autowired
    com.split.user.UserRepository users;
    @Autowired
    AccountDeletionService deletions;
    @TempDir
    Path dir;

    private long aliceId;
    private long bobId;
    private String alice;

    @BeforeEach
    void setUp() throws Exception {
        reset(storage);
        jdbc.sql("DELETE FROM edit_jobs").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        aliceId = user("alice@example.com", encoder.encode(PASSWORD), "USER");
        bobId = user("bob@example.com", encoder.encode(PASSWORD), "USER");
        alice = token("alice@example.com");
    }

    private long user(String email, String hash, String role) {
        return jdbc.sql("""
                INSERT INTO users (email, password_hash, role, email_verified_at) VALUES (:e, :h, :r, now()) RETURNING id
                """).param("e", email).param("h", hash).param("r", role).query(Long.class).single();
    }

    private String token(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(body).get("accessToken").asString();
    }

    private ResultActions deleteMe(String token, String body) throws Exception {
        var request = delete("/api/v1/me").contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private static String confirm(String text) {
        return "{\"confirmation\":\"%s\"}".formatted(text);
    }

    private String object(String key) throws Exception {
        Path file = Files.writeString(dir.resolve(UUID.randomUUID().toString()), "audio");
        storage.put(key, file, "audio/mpeg");
        return key;
    }

    private UUID clip(long owner, String state, String sourceKey, String outputKey) {
        return jdbc.sql("""
                INSERT INTO clips (owner_id, state, title, original_filename, quota_bytes, source_key,
                                   source_duration_ms, output_key, output_size_bytes, output_duration_ms,
                                   expires_at, done_at)
                VALUES (:o, :s, 't', 'f.mp3', 100, :sk, 10000, :ok,
                        CASE WHEN :s = 'DONE' THEN 100 END,
                        CASE WHEN :s = 'DONE' THEN 10000 END,
                        CASE WHEN :s = 'DONE' THEN now() END,
                        CASE WHEN :s = 'DONE' THEN now() END) RETURNING id
                """).param("o", owner).param("s", state).param("sk", sourceKey).param("ok", outputKey)
                .query(UUID.class).single();
    }

    private long count(String table, String where, Object param) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE " + where).param("p", param).query(Long.class).single();
    }

    @Test
    void theRightPasswordDeletesTheAccountItsRowsAndItsFilesAndTouchesNobodyElse() throws Exception {
        String done = "out/a-done";
        String upSource = "src/a-up";
        String failedSource = "src/a-failed";
        String deletedRowKey = "out/a-deleted";
        UUID aDone = clip(aliceId, "DONE", object("src/a-done"), object(done));
        clip(aliceId, "UPLOADED", object(upSource), null);
        clip(aliceId, "FAILED", object(failedSource), null);
        clip(aliceId, "DELETED", null, object(deletedRowKey));   // a half-deleted clip: its object must go too
        jdbc.sql("INSERT INTO edit_jobs (owner_id, clip_id, state, run_after) VALUES (:o, :c, 'PROCESSING', now())")
                .param("o", aliceId).param("c", aDone).update();
        clip(bobId, "DONE", object("src/b"), object("out/b"));

        deleteMe(alice, confirm(PASSWORD)).andExpect(status().isNoContent());

        assertThat(count("users", "id = :p", aliceId)).isZero();
        assertThat(count("clips", "owner_id = :p", aliceId)).isZero();
        assertThat(count("edit_jobs", "owner_id = :p", aliceId)).isZero();
        assertThat(count("refresh_tokens", "user_id = :p", aliceId)).isZero();
        for (String key : new String[] {"src/a-done", done, upSource, failedSource, deletedRowKey}) {
            assertThat(storage.exists(key)).as(key).isFalse();
        }
        // Bob: user, clip and both objects are exactly as before.
        assertThat(count("users", "id = :p", bobId)).isEqualTo(1);
        assertThat(count("clips", "owner_id = :p", bobId)).isEqualTo(1);
        assertThat(storage.exists("src/b")).isTrue();
        assertThat(storage.exists("out/b")).isTrue();
    }

    @Test
    void aWrongPasswordDeletesNothingAndTheAccountKeepsWorking() throws Exception {
        clip(aliceId, "DONE", object("src/a"), object("out/a"));

        deleteMe(alice, confirm("not the password")).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("DELETE_CONFIRMATION_INVALID"));
        deleteMe(alice, confirm("alice@example.com")).andExpect(status().isForbidden());   // the e-mail is not a password

        assertThat(count("users", "id = :p AND status = 'ACTIVE'", aliceId)).isEqualTo(1);
        assertThat(storage.exists("src/a")).isTrue();
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)).andExpect(status().isOk());
    }

    @Test
    void afterTheDeletionTheOldTokenIsRefusedTheLoginFailsAndTheAddressCanBeUsedAgain() throws Exception {
        deleteMe(alice, confirm(PASSWORD)).andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isUnauthorized());
        assertThat(user("alice@example.com", encoder.encode(PASSWORD), "USER")).isPositive();   // the unique e-mail is free
    }

    private String googleOnly(String email, String role) {
        long id = jdbc.sql("""
                INSERT INTO users (email, google_sub, role, email_verified_at) VALUES (:e, :s, :r, now()) RETURNING id
                """).param("e", email).param("s", "sub-" + email).param("r", role).query(Long.class).single();
        return accessTokens.issue(users.findById(id).orElseThrow()).value();
    }

    @Test
    void aGoogleOnlyAccountConfirmsWithItsEmailAddressInAnyCaseAndWithSpaces() throws Exception {
        String google = googleOnly("g@example.com", "USER");

        deleteMe(google, confirm("someone-else@example.com")).andExpect(status().isForbidden());
        deleteMe(google, confirm("DELETE")).andExpect(status().isForbidden());
        assertThat(count("users", "email = :p", "g@example.com")).isEqualTo(1);

        deleteMe(google, confirm("  G@Example.COM ")).andExpect(status().isNoContent());
        assertThat(count("users", "email = :p", "g@example.com")).isZero();
    }

    @Test
    void theOnlyAdministratorCannotDeleteItselfButOneOfTwoCan() throws Exception {
        String admin = googleOnly("admin@example.com", "ADMIN");

        deleteMe(admin, confirm("admin@example.com")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LAST_ADMIN"));
        assertThat(count("users", "email = :p AND status = 'ACTIVE'", "admin@example.com")).isEqualTo(1);

        googleOnly("admin2@example.com", "ADMIN");
        deleteMe(admin, confirm("admin@example.com")).andExpect(status().isNoContent());
        assertThat(count("users", "email = :p", "admin@example.com")).isZero();
    }

    @Test
    void whenTheStorageFailsTheAccountStaysClosedWithItsFilesAndTheRecoveryFinishesIt() throws Exception {
        clip(aliceId, "DONE", object("src/a"), object("out/a"));
        doThrow(new StorageException("down", new RuntimeException())).when(storage).delete(anyString());

        deleteMe(alice, confirm(PASSWORD)).andExpect(status().isNoContent());   // closed; the rest is the recovery's job

        assertThat(count("users", "id = :p AND status = 'DELETING'", aliceId)).isEqualTo(1);
        assertThat(count("refresh_tokens", "user_id = :p AND revoked_at IS NULL", aliceId)).isZero();
        mvc.perform(get("/api/v1/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        // A young deletion may still be running: left alone.
        reset(storage);
        assertThat(deletions.resumeInterrupted(AccountDeletionRecovery.MIN_AGE)).isZero();
        assertThat(count("users", "id = :p", aliceId)).isEqualTo(1);

        jdbc.sql("UPDATE users SET updated_at = now() - interval '1 hour' WHERE id = :id").param("id", aliceId).update();
        assertThat(deletions.resumeInterrupted(AccountDeletionRecovery.MIN_AGE)).isEqualTo(1);
        assertThat(count("users", "id = :p", aliceId)).isZero();
        assertThat(storage.exists("src/a")).isFalse();
        assertThat(storage.exists("out/a")).isFalse();
    }

    @Test
    void aDeletionIsNotConfusedWithASuspensionByTheRecovery() throws Exception {
        jdbc.sql("UPDATE users SET status = 'SUSPENDED', updated_at = now() - interval '1 day' WHERE id = :id")
                .param("id", bobId).update();

        assertThat(deletions.resumeInterrupted(Duration.ZERO)).isZero();
        assertThat(count("users", "id = :p", bobId)).isEqualTo(1);
    }

    @Test
    void aMissingOrBlankConfirmationIs400AndNoTokenIs401() throws Exception {
        deleteMe(alice, "{}").andExpect(status().isBadRequest());
        deleteMe(alice, confirm("")).andExpect(status().isBadRequest());
        deleteMe(null, confirm(PASSWORD)).andExpect(status().isUnauthorized());
        assertThat(count("users", "id = :p", aliceId)).isEqualTo(1);
    }

    @Test
    void aPasswordLongerThanBcryptReadsIsRefusedNotTruncated() throws Exception {
        deleteMe(alice, confirm(PASSWORD + "x".repeat(80))).andExpect(status().isForbidden());
        assertThat(count("users", "id = :p", aliceId)).isEqualTo(1);
    }
}
