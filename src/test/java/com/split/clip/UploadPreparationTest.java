package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.editing.JobRunner;
import com.split.support.PostgresTestConfig;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockPart;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

/** The real behaviour: an upload becomes a finished clip by itself, without any edit. */
@Tag("ffmpeg")
@SpringBootTest(properties = "app.upload.prepare=true")
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class UploadPreparationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final Path FIXTURES = Paths.get("src/test/resources/fixtures/audio");

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    JobRunner runner;

    private String alice;

    @BeforeEach
    void setUp() throws Exception {
        ClipTestSupport.clean(jdbc);
        user("alice@example.com");
        alice = token("alice@example.com");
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

    @Test
    void anUploadedVideoBecomesAReadyMp3ClipByItself() throws Exception {
        upload(alice, "video-with-audio.mp4", "holiday.mp4").andExpect(status().isCreated())
                .andExpect(jsonPath("$.state").value("QUEUED"));

        runner.drain();
        long end = System.nanoTime() + Duration.ofSeconds(30).toNanos();
        String state = "";
        while (!state.equals("DONE") && System.nanoTime() < end) {
            Thread.sleep(100);
            state = jdbc.sql("SELECT state FROM clips").query(String.class).single();
        }

        assertThat(state).isEqualTo("DONE");
        assertThat(jdbc.sql("SELECT count(*) FROM clips WHERE output_key IS NOT NULL AND expires_at IS NOT NULL")
                .query(Integer.class).single()).isOne();
    }
}
