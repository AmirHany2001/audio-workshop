package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.storage.StorageException;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockPart;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** Upload, list and detail through the whole stack (security, controller, service, PostgreSQL, storage, ffprobe). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class UploadIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    @MockitoSpyBean
    StorageService storage;
    @Value("${app.upload.work-dir}")
    Path workDir;

    private long aliceId;
    private String alice;
    private String bob;

    @BeforeEach
    void setUp() throws Exception {
        ClipTestSupport.clean(jdbc);
        aliceId = user("alice@example.com");
        user("bob@example.com");
        alice = token("alice@example.com");
        bob = token("bob@example.com");
        ClipTestSupport.setting(jdbc, "max_upload_bytes", "157286400");
        ClipTestSupport.setting(jdbc, "max_upload_seconds", "600");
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

    private ResultActions upload(String token, String fixture, String uploadedName) throws Exception {
        byte[] bytes = Files.readAllBytes(FIXTURES.resolve(fixture));
        return upload(token, uploadedName, bytes, (long) bytes.length);
    }

    private ResultActions upload(String token, String uploadedName, byte[] bytes, Long contentLength)
            throws Exception {
        MockPart part = new MockPart("file", uploadedName, bytes);
        part.getHeaders().setContentType(MediaType.APPLICATION_OCTET_STREAM);
        MockMultipartHttpServletRequestBuilder request = multipart("/api/v1/clips/uploads").part(part);
        if (contentLength != null) {
            long declared = contentLength + 400;   // the file plus the multipart envelope
            request.with(declaring(declared));
        }
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    /** MockMvc does not compute a Content-Length for multipart, so the test states the size the client would send. */
    private static org.springframework.test.web.servlet.request.RequestPostProcessor declaring(long length) {
        return request -> {
            var spy = org.mockito.Mockito.spy(request);
            org.mockito.Mockito.doReturn(length).when(spy).getContentLengthLong();
            return spy;
        };
    }

    private long clipCount() {
        return jdbc.sql("SELECT count(*) FROM clips").query(Long.class).single();
    }

    private long workFiles() throws Exception {
        if (!Files.exists(workDir)) {
            return 0;
        }
        try (Stream<Path> files = Files.list(workDir)) {
            return files.count();
        }
    }

    // ---- success -------------------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"tone.mp3,song.mp3", "tone.wav,take one.WAV", "tone.m4a,voice.m4a", "video-with-audio.mp4,clip.mp4"})
    void everyAllowedKindIsStoredAndRecorded(String fixture, String name) throws Exception {
        String body = upload(alice, fixture, name).andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("UPLOADED"))
                .andExpect(jsonPath("$.sourceDurationMs").isNumber())
                .andExpect(jsonPath("$.sourceKey").doesNotExist())   // internal
                .andExpect(jsonPath("$.ownerId").doesNotExist())
                .andReturn().getResponse().getContentAsString();

        UUID id = UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asString());
        assertThat(storage.exists("src/" + id)).as("the source object is in storage").isTrue();
        assertThat(workFiles()).as("no work file is left").isZero();
        // the reservation (30 MB) shrank to what a 2-second result needs
        long quota = jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :id").param("id", id)
                .query(Long.class).single();
        assertThat(quota).isLessThan(1024 * 1024).isPositive();
        String title = jdbc.sql("SELECT title FROM clips WHERE id = :id").param("id", id)
                .query(String.class).single();
        assertThat(title).isEqualTo(name.substring(0, name.lastIndexOf('.')));
    }

    @Test
    void theLocationHeaderPointsToTheDetailEndpoint() throws Exception {
        String location = upload(alice, "tone.mp3", "a.mp3").andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        mvc.perform(get(location).header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("UPLOADED"));
    }

    // ---- rejections give the room back and leave nothing behind --------------------------------------------

    @ParameterizedTest
    @CsvSource({
            "text-named.mp3,notes.mp3,415,UPLOAD_TYPE_UNSUPPORTED",   // content is not mp3 (magic bytes)
            "tone.mp3,virus.exe,415,UPLOAD_TYPE_UNSUPPORTED",         // extension not allowed
            "tone.mp3,noextension,415,UPLOAD_TYPE_UNSUPPORTED",
            "tone.mp3,real.wav,415,UPLOAD_TYPE_UNSUPPORTED",          // mp3 bytes under a wav name
            "corrupt.mp3,broken.mp3,415,UPLOAD_TYPE_UNSUPPORTED",     // right header, ffprobe refuses it
            "video-no-audio.mp4,silent.mp4,422,UPLOAD_NO_AUDIO"})
    void aBadFileIsRefusedAndNothingIsLeftBehind(String fixture, String name, int httpStatus, String code)
            throws Exception {
        upload(alice, fixture, name).andExpect(status().is(httpStatus)).andExpect(jsonPath("$.code").value(code));

        assertThat(clipCount()).as("the reservation is gone").isZero();
        assertThat(workFiles()).isZero();
    }

    @Test
    void aTooLongRecordingIsRefused() throws Exception {
        ClipTestSupport.setting(jdbc, "max_upload_seconds", "1");   // the fixture lasts 2 s

        upload(alice, "tone.mp3", "a.mp3").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("UPLOAD_TOO_LONG"));
        assertThat(clipCount()).isZero();
        assertThat(workFiles()).isZero();
    }

    @Test
    void aFileOverTheLimitIsCutAndRefused() throws Exception {
        ClipTestSupport.setting(jdbc, "max_upload_bytes", "1000");   // the fixture is about 33 KB

        upload(alice, "tone.mp3", "a.mp3").andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("UPLOAD_TOO_LARGE"));
        assertThat(clipCount()).isZero();
        assertThat(workFiles()).isZero();
    }

    @Test
    void aDeclaredSizeOverTheLimitIsRefusedBeforeAnythingIsReserved() throws Exception {
        byte[] small = {1, 2, 3};

        upload(alice, "a.mp3", small, 300L * 1024 * 1024).andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.code").value("UPLOAD_TOO_LARGE"));
        assertThat(clipCount()).isZero();
    }

    @Test
    void aRequestWithoutContentLengthIsRefused() throws Exception {
        upload(alice, "a.mp3", new byte[] {1}, null).andExpect(status().isLengthRequired())
                .andExpect(jsonPath("$.code").value("UPLOAD_LENGTH_REQUIRED"));
    }

    @Test
    void aRequestWithoutTheFilePartIsRefusedAndTheRoomIsReleased() throws Exception {
        mvc.perform(multipart("/api/v1/clips/uploads").part(new MockPart("other", "a.mp3", new byte[] {1}))
                        .with(declaring(500))
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("UPLOAD_MISSING_FILE"));
        assertThat(clipCount()).isZero();
    }

    @Test
    void aStorageFailureReleasesTheRoomAndLeavesNothing() throws Exception {
        doThrow(new StorageException("disk full", null)).when(storage).put(anyString(), any(Path.class), anyString());

        upload(alice, "tone.mp3", "a.mp3").andExpect(status().isInternalServerError());

        assertThat(clipCount()).isZero();
        assertThat(workFiles()).isZero();
    }

    // ---- quota ---------------------------------------------------------------------------------------------

    @Test
    void anAccountAtItsLimitIsRefusedWithoutStoringAnything() throws Exception {
        ClipTestSupport.clip(jdbc, aliceId, "UPLOADED", 1000);
        jdbc.sql("UPDATE users SET max_clips_override = 1 WHERE id = :id").param("id", aliceId).update();

        upload(alice, "tone.mp3", "a.mp3").andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        assertThat(clipCount()).isEqualTo(1);
    }

    @Test
    void theReservationNeverGrowsPastTheMaximumResult() {
        assertThat(UploadService.shrunkReservation(2_000, 30L * 1024 * 1024)).isEqualTo(48_000 + 256 * 1024);
        assertThat(UploadService.shrunkReservation(10 * 60 * 1000, 1_000_000)).isEqualTo(1_000_000);
    }

    // ---- security ------------------------------------------------------------------------------------------

    @Test
    void noTokenMeansUnauthorizedOnEveryClipRoute() throws Exception {
        upload(null, "tone.mp3", "a.mp3").andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/clips")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/clips/" + UUID.randomUUID())).andExpect(status().isUnauthorized());
        assertThat(clipCount()).isZero();
    }

    // ---- list and detail -----------------------------------------------------------------------------------

    @Test
    void theListShowsOnlyMyClipsNewestFirstWithTheQuota() throws Exception {
        long bobId = jdbc.sql("SELECT id FROM users WHERE email = 'bob@example.com'").query(Long.class).single();
        ClipTestSupport.clip(jdbc, bobId, "UPLOADED", 500);
        upload(alice, "tone.mp3", "first.mp3").andExpect(status().isCreated());
        upload(alice, "tone.wav", "second.wav").andExpect(status().isCreated());
        ClipTestSupport.clip(jdbc, aliceId, "DELETED", 0);

        mvc.perform(get("/api/v1/clips").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clips", hasSize(2)))
                .andExpect(jsonPath("$.clips[0].title").value("second"))
                .andExpect(jsonPath("$.clips[1].title").value("first"))
                .andExpect(jsonPath("$.quota.clipsUsed").value(2))
                .andExpect(jsonPath("$.quota.clipsMax").value(10))
                .andExpect(jsonPath("$.quota.bytesMax").value(104857600));
    }

    @Test
    void theListIsCappedAtOneHundred() throws Exception {
        jdbc.sql("UPDATE users SET max_clips_override = 500 WHERE id = :id").param("id", aliceId).update();
        for (int i = 0; i < 105; i++) {
            ClipTestSupport.clip(jdbc, aliceId, "UPLOADED", 1);
        }

        mvc.perform(get("/api/v1/clips").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.clips", hasSize(100)))
                .andExpect(jsonPath("$.quota.clipsUsed").value(105));
    }

    @Test
    void someoneElsesClipLooksLikeAClipThatDoesNotExist() throws Exception {
        String body = upload(alice, "tone.mp3", "a.mp3").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonMapper.builder().build().readTree(body).get("id").asString();

        mvc.perform(get("/api/v1/clips/" + id).header(HttpHeaders.AUTHORIZATION, "Bearer " + bob))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLIP_NOT_FOUND"));
        mvc.perform(get("/api/v1/clips/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, "Bearer " + bob))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLIP_NOT_FOUND"));
    }
}
