package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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

/** POST /clips/mix through the whole stack. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class MixEndpointTest {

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

    private ResultActions mix(String token, String body) throws Exception {
        var request = post("/api/v1/clips/mix").contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private static String in(UUID clip, String gain, String start) {
        return "{\"clipId\":\"" + clip + "\"" + (gain == null ? "" : ",\"gain\":" + gain)
                + (start == null ? "" : ",\"startMs\":" + start) + "}";
    }

    private static String body(String... inputs) {
        return "{\"inputs\":[" + String.join(",", inputs) + "]}";
    }

    private UUID done() {
        return JobTestSupport.clip(jdbc, aliceId, "DONE");   // 10 seconds
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    @Test
    void aMixMakesANewQueuedClipWithGainAndStartPerInput() throws Exception {
        UUID a = done();
        UUID b = done();

        String response = mix(alice, body(in(a, null, null), in(b, "0.5", "12000"))).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("QUEUED")).andReturn().getResponse().getContentAsString();

        UUID mixed = UUID.fromString(JsonMapper.builder().build().readTree(response).get("id").asString());
        assertThat(count("clips")).isEqualTo(3);
        var rows = jdbc.sql("SELECT source_clip_id || ':' || gain || ':' || start_offset_ms FROM clip_sources WHERE derived_clip_id = :d ORDER BY position")
                .param("d", mixed).query(String.class).list();
        assertThat(rows).containsExactly(a + ":1.00:0", b + ":0.50:12000");
        assertThat(jdbc.sql("SELECT params->>'kind' FROM edit_jobs").query(String.class).single()).isEqualTo("mix");
        assertThat(jdbc.sql("SELECT title FROM clips WHERE id = :c").param("c", mixed).query(String.class).single()).isEqualTo("Mix");
        // 12 s + 10 s = 22 s long: about 22 x 24000 bytes plus headroom
        assertThat(jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", mixed).query(Long.class).single())
                .isBetween(500_000L, 900_000L);
    }

    @Test
    void theNewClipTakesTheNameTheUserGave() throws Exception {
        UUID a = done();
        mix(alice, "{\"inputs\":[" + in(a, null, null) + "," + in(a, null, "500") + "],\"title\":\"Rain on the roof\"}")
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.title").value("Rain on the roof"));
    }

    @Test
    void theSameClipTwiceAndGainZeroAreAllowed() throws Exception {
        UUID a = done();
        mix(alice, body(in(a, "0", "0"), in(a, "2", "500"))).andExpect(status().isAccepted());
        assertThat(count("clip_sources")).isEqualTo(2);
    }

    @Test
    void noTokenIsRefusedAndSomeoneElsesClipLooksMissing() throws Exception {
        UUID a = done();
        mix(null, body(in(a, null, null), in(a, null, null))).andExpect(status().isUnauthorized());
        mix(bob, body(in(a, null, null), in(a, null, null))).andExpect(status().isNotFound());
        mix(alice, body(in(a, null, null), in(UUID.randomUUID(), null, null))).andExpect(status().isNotFound());
        assertThat(count("edit_jobs")).isZero();
        assertThat(count("clips")).isEqualTo(1);
    }

    @Test
    void aClipThatIsNotFinishedGivesConflict() throws Exception {
        UUID uploaded = JobTestSupport.clip(jdbc, aliceId, "UPLOADED");
        mix(alice, body(in(done(), null, null), in(uploaded, null, null))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLIP_NOT_READY"));
    }

    @Test
    void theRulesOfTheRequest() throws Exception {
        UUID a = done();
        mix(alice, body(in(a, null, null))).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MIX_INVALID_INPUTS"));
        mix(alice, body(in(a, "2.01", null), in(a, null, null))).andExpect(status().isUnprocessableContent());
        mix(alice, body(in(a, "-0.1", null), in(a, null, null))).andExpect(status().isUnprocessableContent());
        mix(alice, body(in(a, null, "-1"), in(a, null, null))).andExpect(status().isUnprocessableContent());
        mix(alice, body(in(a, "2", "0"), in(a, "0", "0"))).andExpect(status().isAccepted());
        String[] eleven = new String[11];
        java.util.Arrays.fill(eleven, in(a, null, null));
        mix(alice, body(eleven)).andExpect(status().isUnprocessableContent());
        for (String bad : new String[] {"", "not json", "{}", "{\"inputs\":null}", "{\"inputs\":[{\"clipId\":\"x\"},{\"clipId\":\"y\"}]}"}) {
            mix(alice, bad).andExpect(status().isBadRequest());
        }
        // an input with neither a clip nor a sound, or with both, is a rule of the request
        mix(alice, body("{}", in(a, null, null))).andExpect(status().isUnprocessableContent());
        mix(alice, body("{\"clipId\":\"" + a + "\",\"soundId\":\"" + UUID.randomUUID() + "\"}", in(a, null, null)))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void theResultMayBeAtMostTwentyMinutesCountingTheStart() throws Exception {
        UUID a = done();
        UUID b = done();
        mix(alice, body(in(a, null, "1190000"), in(b, null, "0"))).andExpect(status().isAccepted());   // ends at 1200 s
        mix(alice, body(in(a, null, "1190001"), in(b, null, "0"))).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MIX_TOO_LONG"));
    }

    @Test
    void theInputsAreProtectedWhileTheMixIsWaiting() throws Exception {
        UUID a = done();
        UUID b = done();
        mix(alice, body(in(a, null, null), in(b, null, null))).andExpect(status().isAccepted());

        mvc.perform(delete("/api/v1/clips/" + a).header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_BUSY"));
    }
}
