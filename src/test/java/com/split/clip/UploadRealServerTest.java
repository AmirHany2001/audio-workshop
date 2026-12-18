package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.databind.json.JsonMapper;

/**
 * Uses a real Tomcat on a real port, because MockMvc cannot show two things: that a big upload does not live in
 * memory, and what happens when the client disconnects in the middle.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(PostgresTestConfig.class)
class UploadRealServerTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final String BOUNDARY = "----aw-test-boundary";

    @LocalServerPort
    int port;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Value("${app.upload.work-dir}")
    Path workDir;

    private String token;

    @BeforeEach
    void setUp() throws Exception {
        ClipTestSupport.clean(jdbc);
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('big@example.com', :h, now())")
                .param("h", encoder.encode(PASSWORD)).update();
        HttpResponse<String> login = HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri("/api/v1/auth/login"))
                .header("Content-Type", "application/json")
                .POST(BodyPublishers.ofString("{\"email\":\"big@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertThat(login.statusCode()).isEqualTo(200);
        token = JsonMapper.builder().build().readTree(login.body()).get("accessToken").asString();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    /** A valid WAV header for {@code dataBytes} of 16-bit stereo 44.1 kHz silence (176,400 bytes per second). */
    private static byte[] wavHeader(long dataBytes) {
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        b.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) (36 + dataBytes))
                .put("WAVE".getBytes(StandardCharsets.US_ASCII)).put("fmt ".getBytes(StandardCharsets.US_ASCII))
                .putInt(16).putShort((short) 1).putShort((short) 2).putInt(44100).putInt(176400)
                .putShort((short) 4).putShort((short) 16).put("data".getBytes(StandardCharsets.US_ASCII))
                .putInt((int) dataBytes);
        return b.array();
    }

    private static byte[] multipartHead(String filename) {
        return ("--" + BOUNDARY + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] multipartTail() {
        return ("\r\n--" + BOUNDARY + "--\r\n").getBytes(StandardCharsets.US_ASCII);
    }

    /** Silence generated on the fly: this test itself never holds the file in memory either. */
    private static InputStream zeros(long count) {
        return new InputStream() {
            private long left = count;

            @Override
            public int read() {
                return left-- > 0 ? 0 : -1;
            }

            @Override
            public int read(byte[] buffer, int off, int len) {
                if (left <= 0) {
                    return -1;
                }
                int n = (int) Math.min(len, left);
                java.util.Arrays.fill(buffer, off, off + n, (byte) 0);
                left -= n;
                return n;
            }
        };
    }

    @Test
    void aHundredMegabyteUploadStaysOutOfMemory() throws Exception {
        long data = 100L * 1024 * 1024;   // about 594 seconds, just under the 600 s limit
        byte[] head = multipartHead("long.wav");
        byte[] wav = wavHeader(data);
        byte[] tail = multipartTail();
        long total = head.length + wav.length + data + tail.length;
        var publisher = BodyPublishers.fromPublisher(BodyPublishers.ofInputStream(() -> new java.io.SequenceInputStream(
                java.util.Collections.enumeration(java.util.List.of(new ByteArrayInputStream(head),
                        new ByteArrayInputStream(wav), zeros(data), new ByteArrayInputStream(tail))))), total);

        System.gc();
        long baseline = liveHeap();
        AtomicLong peak = new AtomicLong(baseline);
        Thread sampler = new Thread(() -> {
            while (!Thread.currentThread().isInterrupted()) {
                peak.accumulateAndGet(liveHeap(), Math::max);
                try {
                    Thread.sleep(300);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
        sampler.setDaemon(true);
        sampler.start();

        HttpResponse<String> response;
        try {
            response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(uri("/api/v1/clips/uploads"))
                    .header("Authorization", "Bearer " + token)
                    .header("Content-Type", "multipart/form-data; boundary=" + BOUNDARY)
                    .POST(publisher).build(), HttpResponse.BodyHandlers.ofString());
        } finally {
            sampler.interrupt();
        }

        assertThat(response.statusCode()).as(response.body()).isEqualTo(201);
        long growthMb = (peak.get() - baseline) / (1024 * 1024);
        // Holding the file would show 100 MB or more. A fixed copy buffer and a few caches stay far below.
        assertThat(growthMb).as("live heap growth in MB during a 100 MB upload").isLessThan(50);
        assertThat(workFiles()).isZero();
    }

    /** Memory that is really in use (after a collection), so garbage waiting to be collected does not count. */
    private static long liveHeap() {
        System.gc();
        Runtime rt = Runtime.getRuntime();
        return rt.totalMemory() - rt.freeMemory();
    }

    @Test
    void aClientThatDisconnectsInTheMiddleLeavesNothingBehind() throws Exception {
        byte[] head = multipartHead("cut.wav");
        long declaredData = 50L * 1024 * 1024;
        long total = head.length + 44 + declaredData + multipartTail().length;
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("localhost", port), 5000);
            OutputStream out = socket.getOutputStream();
            out.write(("POST /api/v1/clips/uploads HTTP/1.1\r\nHost: localhost\r\nAuthorization: Bearer " + token
                    + "\r\nContent-Type: multipart/form-data; boundary=" + BOUNDARY + "\r\nContent-Length: " + total
                    + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            out.write(head);
            out.write(wavHeader(declaredData));
            out.write(new byte[1024 * 1024]);   // 1 MB of 50, then the connection is dropped
            out.flush();
        }

        // the server notices the broken body asynchronously: wait for it to clean up
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline && (clipCount() != 0 || workFiles() != 0)) {
            Thread.sleep(200);
        }
        assertThat(clipCount()).as("the reservation was released").isZero();
        assertThat(workFiles()).as("no work file was left").isZero();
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
}
