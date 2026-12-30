package com.split.separation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** The whole separation through HTTP and PostgreSQL. Only the other machine and the temporary URLs are faked. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class SeparationIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    SeparationRunner runner;
    @Autowired
    SeparationCleanup cleanup;
    @MockitoBean
    SeparationWorker worker;
    @MockitoSpyBean
    StorageService storage;
    @TempDir
    Path temp;

    private long aliceId;
    private String alice;
    private String bob;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.sql("DELETE FROM separations").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        aliceId = user("alice@example.com");
        user("bob@example.com");
        alice = token("alice@example.com");
        bob = token("bob@example.com");
        when(worker.isConfigured()).thenReturn(true);
        when(worker.submit(any(), any(), any())).thenReturn("fc-1");
        doReturn(true).when(storage).canPresign();
        doReturn(URI.create("https://bucket.test/in")).when(storage).presignDownload(anyString(), any());
        doAnswer(call -> URI.create("https://bucket.test/" + call.getArgument(0))).when(storage)
                .presignUpload(anyString(), anyString(), any());
    }

    private long user(String email) {
        return jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now()) RETURNING id")
                .param("e", email).param("h", encoder.encode(PASSWORD)).query(Long.class).single();
    }

    private String token(String email) throws Exception {
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonMapper.builder().build().readTree(body).get("accessToken").asString();
    }

    private UUID clip(int durationMs) {
        return jdbc.sql("""
                INSERT INTO clips (owner_id, state, title, original_filename, quota_bytes, output_key,
                                   output_size_bytes, output_duration_ms, expires_at, done_at)
                VALUES (:o, 'DONE', 'Song', 'f.mp3', 100, 'out/x', 100, :ms, now() + interval '30 days', now())
                RETURNING id
                """).param("o", aliceId).param("ms", durationMs).query(UUID.class).single();
    }

    private ResultActions start(String token, UUID clip, String mode) throws Exception {
        return mvc.perform(post("/api/v1/clips/" + clip + "/separations")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"mode\":\"" + mode + "\"}"));
    }

    private UUID started(UUID clip, String mode) throws Exception {
        String body = start(alice, clip, mode).andExpect(status().isAccepted())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asString());
    }

    /** The worker "uploads" the stems and says it is done. */
    private UUID finished(UUID clip) throws Exception {
        UUID id = started(clip, "TWO");
        runner.advance();
        Path file = Files.write(temp.resolve("stem.mp3"), new byte[] {1, 2, 3, 4, 5});
        storage.put("sep/" + id + "/vocals", file, "audio/mpeg");
        storage.put("sep/" + id + "/music", file, "audio/mpeg");
        var stem = new SeparationWorker.Stem(5, 10_000);
        when(worker.poll("fc-1")).thenReturn(
                new SeparationWorker.Progress("DONE", Map.of("vocals", stem, "music", stem), null));
        runner.advance();
        return id;
    }

    private ResultActions read(String token, String path) throws Exception {
        return mvc.perform(get("/api/v1" + path).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions save(String token, UUID id, String stem) throws Exception {
        return mvc.perform(post("/api/v1/separations/" + id + "/stems/" + stem + "/save")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String state(UUID id) {
        return jdbc.sql("SELECT state || coalesce('/' || error_code, '') FROM separations WHERE id = :id")
                .param("id", id).query(String.class).single();
    }

    @Test
    void aSeparationIsSentToTheWorkerAndItsResultIsShown() throws Exception {
        UUID clip = clip(10_000);

        UUID id = finished(clip);

        read(alice, "/separations/" + id).andExpect(status().isOk()).andExpect(jsonPath("$.state").value("DONE"))
                .andExpect(jsonPath("$.stems.length()").value(2)).andExpect(jsonPath("$.stems[0].name").value("music"))
                .andExpect(jsonPath("$.stems[0].saved").value(false));
        read(alice, "/clips/" + clip + "/separations").andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.remainingToday").value(4)).andExpect(jsonPath("$.items.length()").value(1));
        verify(worker, times(1)).submit(any(), any(), any());
    }

    @Test
    void onlyTheOwnerSeesPlaysAndSavesTheResult() throws Exception {
        UUID clip = clip(10_000);
        UUID id = finished(clip);

        start(bob, clip, "TWO").andExpect(status().isNotFound());
        read(bob, "/separations/" + id).andExpect(status().isNotFound());
        read(bob, "/separations/" + id + "/stems/vocals").andExpect(status().isNotFound());
        save(bob, id, "vocals").andExpect(status().isNotFound());
        read(alice, "/separations/" + id + "/stems/drums").andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/separations/" + id + "/stems/vocals").header(HttpHeaders.AUTHORIZATION,
                        "Bearer " + alice).header(HttpHeaders.RANGE, "bytes=1-2"))
                .andExpect(status().isPartialContent());
    }

    @Test
    void aSavedStemBecomesAClipOnceAndSurvivesTheCleanup() throws Exception {
        UUID clip = clip(10_000);
        UUID id = finished(clip);

        save(alice, id, "vocals").andExpect(status().isCreated()).andExpect(jsonPath("$.clipId").exists());
        save(alice, id, "vocals").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STEM_ALREADY_SAVED"));

        assertThat(jdbc.sql("SELECT state || '/' || title FROM clips WHERE output_key = :k")
                .param("k", "sep/" + id + "/vocals").query(String.class).single()).isEqualTo("DONE/Song (vocals)");
        assertThat(jdbc.sql("SELECT source_clip_id FROM clip_sources").query(UUID.class).single()).isEqualTo(clip);

        jdbc.sql("UPDATE separations SET created_at = now() - interval '2 days', expires_at = now() - interval '1 day'")
                .update();
        cleanup.sweep();

        assertThat(storage.exists("sep/" + id + "/vocals")).isTrue();
        assertThat(storage.exists("sep/" + id + "/music")).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM separations").query(Long.class).single()).isZero();
    }

    @Test
    void theLimitsProtectTheMoney() throws Exception {
        start(alice, clip(400_000), "TWO").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SEPARATION_TOO_LONG"));

        UUID clip = clip(10_000);
        started(clip, "FOUR");
        start(alice, clip, "TWO").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SEPARATION_ACTIVE"));

        jdbc.sql("UPDATE separations SET state = 'FAILED'").update();
        for (int i = 0; i < 4; i++) {
            started(clip, "TWO");
            jdbc.sql("UPDATE separations SET state = 'FAILED'").update();
        }
        start(alice, clip, "TWO").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("SEPARATION_DAILY_LIMIT"));

        // the admin's own number for this account wins over the default, higher or lower
        jdbc.sql("UPDATE users SET daily_splits_override = 0").update();
        start(alice, clip, "TWO").andExpect(status().isTooManyRequests());
        jdbc.sql("UPDATE users SET daily_splits_override = 100").update();
        start(alice, clip, "TWO").andExpect(status().isAccepted());
    }

    @Test
    void withoutAWorkerTheFeatureIsOff() throws Exception {
        when(worker.isConfigured()).thenReturn(false);
        UUID clip = clip(10_000);

        start(alice, clip, "TWO").andExpect(status().isServiceUnavailable());
        read(alice, "/clips/" + clip + "/separations").andExpect(jsonPath("$.available").value(false));
        verify(worker, never()).submit(any(), any(), any());
    }

    @Test
    void aWorkerThatFailsOrCannotBeReachedEndsTheSeparationWithACode() throws Exception {
        UUID clip = clip(10_000);
        UUID rejected = started(clip, "TWO");
        runner.advance();
        when(worker.poll("fc-1")).thenReturn(new SeparationWorker.Progress("FAILED", Map.of(), "TOO_LONG"));
        runner.advance();
        assertThat(state(rejected)).isEqualTo("FAILED/TOO_LONG");

        when(worker.submit(any(), any(), any())).thenThrow(new SeparationWorker.WorkerException("down"));
        UUID unreachable = started(clip, "TWO");
        runner.advance();
        assertThat(state(unreachable)).isEqualTo("QUEUED");
        jdbc.sql("UPDATE separations SET created_at = now() - interval '11 minutes' WHERE id = :id")
                .param("id", unreachable).update();
        runner.advance();
        assertThat(state(unreachable)).isEqualTo("FAILED/WORKER_UNAVAILABLE");
    }

    @Test
    void doneWithoutTheFilesIsNotDone() throws Exception {
        UUID id = started(clip(10_000), "TWO");
        runner.advance();
        var stem = new SeparationWorker.Stem(5, 10_000);
        when(worker.poll("fc-1")).thenReturn(
                new SeparationWorker.Progress("DONE", Map.of("vocals", stem, "music", stem), null));

        runner.advance();

        assertThat(state(id)).isEqualTo("FAILED/WORKER_FAILED");
    }
}
