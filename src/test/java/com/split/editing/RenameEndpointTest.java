package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** PATCH /clips/{id}: a new title, in the states where nothing else is writing the clip. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class RenameEndpointTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;

    private long aliceId;
    private String alice;
    private String bob;

    @BeforeEach
    void setUp() throws Exception {
        JobTestSupport.clean(jdbc);
        aliceId = user("alice@example.com");
        user("bob@example.com");
        alice = token("alice@example.com");
        bob = token("bob@example.com");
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

    private ResultActions rename(String token, UUID id, String body) throws Exception {
        var request = patch("/api/v1/clips/" + id).contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private String title(UUID id) {
        return jdbc.sql("SELECT title FROM clips WHERE id = :c").param("c", id).query(String.class).single();
    }

    @Test
    void aFinishedClipTakesANewTitleAndNothingElseChanges() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        long quota = jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", clip).query(Long.class).single();

        rename(alice, clip, "{\"title\":\"  My wedding song \"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("My wedding song")).andExpect(jsonPath("$.state").value("DONE"));

        assertThat(title(clip)).isEqualTo("My wedding song");
        assertThat(jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", clip).query(Long.class).single()).isEqualTo(quota);
        rename(alice, clip, "{\"title\":\"أغنية الفرح\"}").andExpect(status().isOk());
        assertThat(title(clip)).isEqualTo("أغنية الفرح");
    }

    @Test
    void uploadedAndFailedClipsMayBeRenamedToo() throws Exception {
        for (String state : new String[] {"UPLOADED", "FAILED"}) {
            UUID clip = JobTestSupport.clip(jdbc, aliceId, state);
            rename(alice, clip, "{\"title\":\"x-" + state + "\"}").andExpect(status().isOk());
            assertThat(title(clip)).isEqualTo("x-" + state);
        }
    }

    @Test
    void aClipThatIsWorkingCannotBeRenamed() throws Exception {
        for (String state : new String[] {"QUEUED", "PROCESSING", "PENDING_UPLOAD"}) {
            UUID clip = JobTestSupport.clip(jdbc, aliceId, state);
            rename(alice, clip, "{\"title\":\"new\"}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_BUSY"));
            assertThat(title(clip)).isEqualTo("t");
        }
    }

    @Test
    void someoneElsesOrMissingOrDeletedClipLooksMissing() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        UUID deleted = JobTestSupport.clip(jdbc, aliceId, "DELETED");
        rename(bob, clip, "{\"title\":\"mine now\"}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLIP_NOT_FOUND"));
        rename(alice, UUID.randomUUID(), "{\"title\":\"x\"}").andExpect(status().isNotFound());
        rename(alice, deleted, "{\"title\":\"x\"}").andExpect(status().isNotFound());
        rename(null, clip, "{\"title\":\"x\"}").andExpect(status().isUnauthorized());
        assertThat(title(clip)).isEqualTo("t");
    }

    @Test
    void theTitleRules() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        for (String bad : new String[] {"", "   ", "\\u0001\\u0002", "x".repeat(201)}) {
            rename(alice, clip, "{\"title\":\"" + bad + "\"}").andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value("CLIP_INVALID_TITLE"));
        }
        rename(alice, clip, "{\"title\":\"" + "x".repeat(200) + "\"}").andExpect(status().isOk());
        for (String malformed : new String[] {"", "not json", "{}", "{\"title\":null}"}) {
            rename(alice, clip, malformed).andExpect(status().isBadRequest());
        }
        assertThat(title(clip)).isEqualTo("x".repeat(200));
    }
}
