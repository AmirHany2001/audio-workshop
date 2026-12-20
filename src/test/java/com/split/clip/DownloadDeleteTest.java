package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;

import com.split.storage.StorageException;
import com.split.storage.StorageService;
import com.split.support.PostgresTestConfig;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Download (with ranges) and delete, over real HTTP: the streaming body runs in an async dispatch, which MockMvc skips. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class DownloadDeleteTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final int SIZE = 5 * 1024 * 1024;

    @LocalServerPort
    int port;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    @MockitoSpyBean
    StorageService storage;

    private final HttpClient http = HttpClient.newHttpClient();
    private final AtomicInteger opened = new AtomicInteger();
    private final AtomicInteger closed = new AtomicInteger();
    private long aliceId;
    private String alice;
    private String bob;
    private byte[] content;

    @BeforeEach
    void setUp() throws Exception {
        ClipTestSupport.clean(jdbc);
        aliceId = user("alice@example.com");
        user("bob@example.com");
        alice = token("alice@example.com");
        bob = token("bob@example.com");
        content = new byte[SIZE];
        new Random(42).nextBytes(content);
        opened.set(0);
        closed.set(0);
        // count every stream the storage hands out, and every one that gets closed
        doAnswer(inv -> counted((InputStream) inv.callRealMethod())).when(storage).open(anyString());
        doAnswer(inv -> counted((InputStream) inv.callRealMethod())).when(storage)
                .openRange(anyString(), org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.anyLong());
    }

    private InputStream counted(InputStream real) {
        opened.incrementAndGet();
        return new FilterInputStream(real) {
            private boolean done;

            @Override
            public void close() throws IOException {
                if (!done) {
                    done = true;
                    closed.incrementAndGet();
                }
                super.close();
            }
        };
    }

    private long user(String email) {
        return jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now()) RETURNING id")
                .param("e", email).param("h", encoder.encode(PASSWORD)).query(Long.class).single();
    }

    private String token(String email) throws Exception {
        HttpResponse<String> r = http.send(request("/api/v1/auth/login", null).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString("{\"email\":\"%s\",\"password\":\"%s\"}"
                        .formatted(email, PASSWORD))).build(), HttpResponse.BodyHandlers.ofString());
        return JsonMapper.builder().build().readTree(r.body()).get("accessToken").asString();
    }

    private HttpRequest.Builder request(String path, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return b;
    }

    /** A DONE clip with a real file in storage, inserted with SQL so the test does not depend on the jobs. */
    private UUID doneClip(long ownerId, byte[] bytes, String title) throws Exception {
        UUID id = UUID.randomUUID();
        String key = "out/" + id;
        Path file = Files.createTempFile("clip", ".mp3");
        Files.write(file, bytes);
        storage.put(key, file, "audio/mpeg");
        Files.delete(file);
        jdbc.sql("""
                INSERT INTO clips (id, owner_id, state, title, original_filename, output_key, output_size_bytes,
                                   output_duration_ms, quota_bytes, done_at, expires_at)
                VALUES (:id, :o, 'DONE', :t, 'f.mp3', :k, :s, 1000, 5000, now(), now() + interval '7 days')
                """).param("id", id).param("o", ownerId).param("t", title).param("k", key).param("s", bytes.length)
                .update();
        return id;
    }

    private HttpResponse<byte[]> download(UUID id, String token, String range) throws Exception {
        HttpRequest.Builder b = request("/api/v1/clips/" + id + "/download", token);
        if (range != null) {
            b.header("Range", range);
        }
        return http.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    /** An UPLOADED clip: the file waits in storage under a source key, nothing has been edited yet. */
    private UUID uploadedClip(long ownerId, byte[] bytes, String filename) throws Exception {
        UUID id = UUID.randomUUID();
        String key = "src/" + id;
        Path file = Files.createTempFile("clip", ".bin");
        Files.write(file, bytes);
        storage.put(key, file, "application/octet-stream");
        Files.delete(file);
        jdbc.sql("""
                INSERT INTO clips (id, owner_id, state, title, original_filename, source_key, source_size_bytes,
                                   source_duration_ms, quota_bytes)
                VALUES (:id, :o, 'UPLOADED', 'u', :f, :k, :s, 1000, 5000)
                """).param("id", id).param("o", ownerId).param("f", filename).param("k", key)
                .param("s", bytes.length).update();
        return id;
    }

    private HttpResponse<byte[]> source(UUID id, String token, String range) throws Exception {
        HttpRequest.Builder b = request("/api/v1/clips/" + id + "/source", token);
        if (range != null) {
            b.header("Range", range);
        }
        return http.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    private HttpResponse<String> delete(UUID id, String token, String language) throws Exception {
        HttpRequest.Builder b = request("/api/v1/clips/" + id, token);
        if (language != null) {
            b.header("Accept-Language", language);
        }
        return http.send(b.DELETE().build(), HttpResponse.BodyHandlers.ofString());
    }

    private static JsonNode json(String body) {
        return JsonMapper.builder().build().readTree(body);
    }

    // ---- download ------------------------------------------------------------------------------------------

    @Test
    void theWholeFileIsSentWithTheRightHeaders() throws Exception {
        UUID id = doneClip(aliceId, content, "My Song");

        HttpResponse<byte[]> r = download(id, alice, null);

        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).isEqualTo(content);
        assertThat(r.headers().firstValue("Content-Type")).contains("audio/mpeg");
        assertThat(r.headers().firstValue("Accept-Ranges")).contains("bytes");
        assertThat(r.headers().firstValue("Content-Length")).contains(String.valueOf(SIZE));
        assertThat(r.headers().firstValue("Content-Disposition").orElse("")).startsWith("attachment")
                .contains("My Song.mp3");
        assertThat(closed.get()).as("every storage stream was closed").isEqualTo(opened.get());
    }

    @Test
    void anUploadedClipsSourceIsServedToItsOwnerWithItsAudioType() throws Exception {
        UUID id = uploadedClip(aliceId, content, "take.WAV");

        HttpResponse<byte[]> r = source(id, alice, null);

        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).isEqualTo(content);
        assertThat(r.headers().firstValue("Content-Type")).contains("audio/wav");
        assertThat(closed.get()).as("every storage stream was closed").isEqualTo(opened.get());
    }

    @Test
    void theSourceSupportsOneRange() throws Exception {
        UUID id = uploadedClip(aliceId, content, "take.m4a");

        HttpResponse<byte[]> r = source(id, alice, "bytes=10-19");

        assertThat(r.statusCode()).isEqualTo(206);
        assertThat(r.body()).isEqualTo(Arrays.copyOfRange(content, 10, 20));
        assertThat(r.headers().firstValue("Content-Type")).contains("audio/mp4");
    }

    @Test
    void theSourceOfSomeoneElsesClipIsNotFoundAndAnonymousIsRefused() throws Exception {
        UUID id = uploadedClip(aliceId, content, "a.mp3");

        assertThat(source(id, bob, null).statusCode()).isEqualTo(404);
        assertThat(source(id, null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void theSourceIsOnlyForClipsThatWaitForTheirFirstEdit() throws Exception {
        UUID done = doneClip(aliceId, content, "t");

        assertThat(source(done, alice, null).statusCode()).isEqualTo(409);
    }

    @ParameterizedTest
    @CsvSource({
            "bytes=0-99,0,100",
            "bytes=1000-1999,1000,1000",
            "bytes=5242780-,5242780,100",       // open ended: to the last byte
            "bytes=-500,5242380,500",           // the last 500 bytes
            "bytes=5242000-9999999,5242000,880" // an end past the file is cut at the end
    })
    void oneRangeGivesPartialContentWithExactlyThoseBytes(String header, int start, int length) throws Exception {
        UUID id = doneClip(aliceId, content, "t");

        HttpResponse<byte[]> r = download(id, alice, header);

        assertThat(r.statusCode()).isEqualTo(206);
        assertThat(r.body()).isEqualTo(Arrays.copyOfRange(content, start, start + length));
        assertThat(r.headers().firstValue("Content-Range"))
                .contains("bytes %d-%d/%d".formatted(start, start + length - 1, SIZE));
        assertThat(r.headers().firstValue("Content-Length")).contains(String.valueOf(length));
    }

    @Test
    void aRangeStartingPastTheEndIsNotSatisfiable() throws Exception {
        UUID id = doneClip(aliceId, content, "t");

        HttpResponse<byte[]> r = download(id, alice, "bytes=" + SIZE + "-" + (SIZE + 10));

        assertThat(r.statusCode()).isEqualTo(416);
        assertThat(r.headers().firstValue("Content-Range")).contains("bytes */" + SIZE);
    }

    @ParameterizedTest
    @CsvSource({"bytes=0-10;20-30", "bytes=abc", "items=0-5", "bytes=9-3"})
    void severalOrUnreadableRangesSendTheWholeFile(String header) throws Exception {
        UUID id = doneClip(aliceId, content, "t");

        HttpResponse<byte[]> r = download(id, alice, header.replace(';', ','));

        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.body()).hasSize(SIZE);
    }

    @Test
    void aClientThatStopsMidDownloadIsNotAnErrorAndTheStorageStreamIsClosed() throws Exception {
        byte[] big = new byte[40 * 1024 * 1024];
        new Random(1).nextBytes(big);
        UUID id = doneClip(aliceId, big, "big");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), 5000);
            OutputStream out = socket.getOutputStream();
            out.write(("GET /api/v1/clips/" + id + "/download HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer "
                    + alice + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.flush();
            socket.getInputStream().readNBytes(64 * 1024);   // take a little, then walk away
        }
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline && (opened.get() == 0 || closed.get() != opened.get())) {
            Thread.sleep(100);
        }
        assertThat(opened.get()).isEqualTo(1);
        assertThat(closed.get()).as("the stream from storage was closed after the client left").isEqualTo(1);
    }

    // ---- ownership matrix ----------------------------------------------------------------------------------

    @Test
    void everyClipRouteTreatsOwnerStrangerAndAnonymousCorrectly() throws Exception {
        UUID id = doneClip(aliceId, content, "mine");
        String detail = "/api/v1/clips/" + id;

        // anonymous: 401 on all of them
        assertThat(http.send(request(detail, null).GET().build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(401);
        assertThat(download(id, null, null).statusCode()).isEqualTo(401);
        assertThat(delete(id, null, null).statusCode()).isEqualTo(401);

        // a stranger: 404 (the same answer as a clip that does not exist), and nothing changes
        assertThat(http.send(request(detail, bob).GET().build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(404);
        assertThat(download(id, bob, null).statusCode()).isEqualTo(404);
        HttpResponse<String> strangerDelete = delete(id, bob, null);
        assertThat(strangerDelete.statusCode()).isEqualTo(404);
        assertThat(json(strangerDelete.body()).get("code").asString()).isEqualTo("CLIP_NOT_FOUND");
        assertThat(storage.exists("out/" + id)).isTrue();
        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Long.class).single()).isEqualTo(1);

        // the owner: all work
        assertThat(http.send(request(detail, alice).GET().build(), HttpResponse.BodyHandlers.ofString())
                .statusCode()).isEqualTo(200);
        assertThat(download(id, alice, null).statusCode()).isEqualTo(200);
        assertThat(delete(id, alice, null).statusCode()).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource({"PENDING_UPLOAD", "UPLOADED", "QUEUED", "PROCESSING", "FAILED"})
    void aClipThatIsNotDoneCannotBeDownloaded(String state) throws Exception {
        ClipTestSupport.clip(jdbc, aliceId, state, 100);
        UUID id = jdbc.sql("SELECT id FROM clips").query(UUID.class).single();

        HttpResponse<byte[]> r = download(id, alice, null);

        assertThat(r.statusCode()).isEqualTo(409);
        assertThat(json(new String(r.body(), StandardCharsets.UTF_8)).get("code").asString())
                .isEqualTo("CLIP_NOT_READY");
    }

    // ---- delete --------------------------------------------------------------------------------------------

    @Test
    void deleteRemovesTheFilesTheRowAndFreesTheQuotaWithAnEnglishMessage() throws Exception {
        UUID id = doneClip(aliceId, content, "t");
        long before = usedBytes();

        HttpResponse<String> r = delete(id, alice, null);

        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(json(r.body()).get("code").asString()).isEqualTo("CLIP_DELETED");
        assertThat(json(r.body()).get("message").asString()).isEqualTo("The clip was deleted.");
        assertThat(storage.exists("out/" + id)).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Long.class).single()).isZero();
        assertThat(before).isEqualTo(5000);
        assertThat(usedBytes()).isZero();
    }

    @Test
    void theDeleteMessageFollowsTheRequestLanguage() throws Exception {
        UUID id = doneClip(aliceId, content, "t");

        HttpResponse<String> r = delete(id, alice, "ar");

        assertThat(json(r.body()).get("message").asString()).isEqualTo("تم حذف الملف بنجاح.");
        assertThat(json(r.body()).get("code").asString()).isEqualTo("CLIP_DELETED");   // the code never changes
    }

    @Test
    void anUploadedClipIsDeletedWithItsSourceObject() throws Exception {
        UUID id = UUID.randomUUID();
        Path file = Files.createTempFile("src", ".bin");
        Files.write(file, new byte[] {1, 2, 3});
        storage.put("src/" + id, file, "audio/mpeg");
        Files.delete(file);
        jdbc.sql("""
                INSERT INTO clips (id, owner_id, state, title, original_filename, source_key, source_size_bytes,
                                   source_duration_ms, quota_bytes)
                VALUES (:id, :o, 'UPLOADED', 't', 'f.mp3', :k, 3, 1000, 100)
                """).param("id", id).param("o", aliceId).param("k", "src/" + id).update();

        assertThat(delete(id, alice, null).statusCode()).isEqualTo(200);
        assertThat(storage.exists("src/" + id)).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"PENDING_UPLOAD", "QUEUED", "PROCESSING"})
    void aClipWithWorkInProgressCannotBeDeleted(String state) throws Exception {
        ClipTestSupport.clip(jdbc, aliceId, state, 100);
        UUID id = jdbc.sql("SELECT id FROM clips").query(UUID.class).single();

        HttpResponse<String> r = delete(id, alice, null);

        assertThat(r.statusCode()).isEqualTo(409);
        assertThat(json(r.body()).get("code").asString()).isEqualTo("CLIP_BUSY");
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo(state);
    }

    @Test
    void deletingTwiceGivesNotFoundTheSecondTime() throws Exception {
        UUID id = doneClip(aliceId, content, "t");

        assertThat(delete(id, alice, null).statusCode()).isEqualTo(200);
        assertThat(delete(id, alice, null).statusCode()).isEqualTo(404);
    }

    @Test
    void ifTheStorageFailsTheClipIsStillHiddenAndFreeAndTheRowWaitsForTheSweep(@TempDir Path ignored)
            throws Exception {
        UUID id = doneClip(aliceId, content, "t");
        doThrow(new StorageException("down", null)).when(storage).delete(anyString());

        HttpResponse<String> r = delete(id, alice, null);

        assertThat(r.statusCode()).as("the user sees a successful delete").isEqualTo(200);
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :id").param("id", id).query(String.class).single())
                .isEqualTo("DELETED");
        assertThat(usedBytes()).as("the quota is already free").isZero();
        HttpResponse<String> list = http.send(request("/api/v1/clips", alice).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(json(list.body()).get("clips")).isEmpty();   // and the clip is hidden from the list
    }

    private long usedBytes() {
        return jdbc.sql("SELECT coalesce(sum(quota_bytes),0) FROM clips WHERE state NOT IN ('FAILED','EXPIRED','DELETED')")
                .query(Long.class).single();
    }
}
