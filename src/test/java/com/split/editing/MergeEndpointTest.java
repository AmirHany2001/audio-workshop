package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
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

/** POST /clips/merge through the whole stack: security, the rules of the request, ownership, quota, PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class MergeEndpointTest {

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

    private ResultActions merge(String token, String body) throws Exception {
        var request = post("/api/v1/clips/merge").contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        return mvc.perform(request);
    }

    private static String body(Integer crossfade, UUID... ids) {
        String list = java.util.Arrays.stream(ids).map(id -> "\"" + id + "\"").collect(Collectors.joining(","));
        return "{\"clipIds\":[" + list + "]" + (crossfade == null ? "" : ",\"crossfadeMs\":" + crossfade) + "}";
    }

    private UUID done() {
        return JobTestSupport.clip(jdbc, aliceId, "DONE");   // 10 seconds
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    @Test
    void aMergeMakesANewQueuedClipAndLeavesTheInputsAlone() throws Exception {
        UUID a = done();
        UUID b = done();

        String response = merge(alice, body(null, a, b)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.state").value("QUEUED")).andReturn().getResponse().getContentAsString();

        UUID merged = UUID.fromString(JsonMapper.builder().build().readTree(response).get("id").asString());
        assertThat(merged).isNotIn(a, b);
        assertThat(count("clips")).isEqualTo(3);
        assertThat(count("edit_jobs")).isEqualTo(1);
        List<String> sources = jdbc.sql("SELECT source_clip_id || ':' || position FROM clip_sources WHERE derived_clip_id = :d ORDER BY position")
                .param("d", merged).query(String.class).list();
        assertThat(sources).containsExactly(a + ":0", b + ":1");
        assertThat(jdbc.sql("SELECT params->>'crossfadeMs' FROM edit_jobs").query(String.class).single()).isEqualTo("2000");
        assertThat(jdbc.sql("SELECT title FROM clips WHERE id = :c").param("c", merged).query(String.class).single())
                .isEqualTo("Merged");
        // 10 s + 10 s - 2 s overlap = 18 s: about 18 x 24000 bytes plus headroom, and not more than the room of a clip
        assertThat(jdbc.sql("SELECT quota_bytes FROM clips WHERE id = :c").param("c", merged).query(Long.class).single())
                .isBetween(400_000L, 800_000L);
        for (UUID input : List.of(a, b)) {
            var row = jdbc.sql("SELECT state || '/' || output_key FROM clips WHERE id = :c").param("c", input)
                    .query(String.class).single();
            assertThat(row).isEqualTo("DONE/out/x");
        }
    }

    @Test
    void theNewClipTakesTheNameTheUserGaveOrMerged() throws Exception {
        UUID a = done();
        UUID b = done();
        var named = merge(alice, "{\"clipIds\":[\"" + a + "\",\"" + b + "\"],\"title\":\"  Wedding intro \\u0001 \"}")
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.title").value("Wedding intro")).andReturn();
        merge(alice, "{\"clipIds\":[\"" + a + "\",\"" + b + "\"],\"title\":\"   \"}")
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.title").value("Merged"));
        merge(alice, "{\"clipIds\":[\"" + a + "\",\"" + b + "\"],\"title\":\"" + "x".repeat(201) + "\"}")
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("CLIP_INVALID_TITLE"));
        assertThat(named).isNotNull();
    }

    @Test
    void theSameClipMayBeUsedTwice() throws Exception {
        UUID a = done();

        merge(alice, body(0, a, a)).andExpect(status().isAccepted());

        assertThat(count("clip_sources")).isEqualTo(2);
        assertThat(jdbc.sql("SELECT params->>'crossfadeMs' FROM edit_jobs").query(String.class).single()).isEqualTo("0");
    }

    @Test
    void noTokenIsRefused() throws Exception {
        merge(null, body(null, done(), done())).andExpect(status().isUnauthorized());
        assertThat(count("edit_jobs")).isZero();
    }

    @Test
    void someoneElsesClipAndAMissingClipBothLookMissing() throws Exception {
        UUID mine = done();
        UUID alices = done();

        merge(bob, body(null, alices, alices)).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLIP_NOT_FOUND"));
        merge(alice, body(null, mine, UUID.randomUUID())).andExpect(status().isNotFound());
        // one of the two is not the caller's: the whole request fails, nothing is created
        long bobId = jdbc.sql("SELECT id FROM users WHERE email = 'bob@example.com'").query(Long.class).single();
        UUID bobs = JobTestSupport.clip(jdbc, bobId, "DONE");
        merge(alice, body(null, mine, bobs)).andExpect(status().isNotFound());
        assertThat(count("clips")).isEqualTo(3);
        assertThat(count("edit_jobs")).isZero();
        assertThat(count("clip_sources")).isZero();
    }

    @Test
    void aClipThatIsNotFinishedCannotBeMerged() throws Exception {
        UUID uploaded = JobTestSupport.clip(jdbc, aliceId, "UPLOADED");

        merge(alice, body(null, done(), uploaded)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CLIP_NOT_READY"));
        assertThat(count("edit_jobs")).isZero();
    }

    @Test
    void twoToTenClipsAreRequired() throws Exception {
        UUID a = done();
        merge(alice, body(null, a)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MERGE_INVALID_INPUTS"));
        merge(alice, "{\"clipIds\":[]}").andExpect(status().isUnprocessableContent());
        UUID[] eleven = new UUID[11];
        java.util.Arrays.fill(eleven, a);
        merge(alice, body(0, eleven)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MERGE_INVALID_INPUTS"));
        UUID[] ten = new UUID[10];
        java.util.Arrays.fill(ten, a);
        merge(alice, body(0, ten)).andExpect(status().isAccepted());
    }

    @Test
    void malformedRequestsAre400() throws Exception {
        for (String bad : new String[] {"", "not json", "{}", "{\"clipIds\":null}", "{\"clipIds\":[null,null]}",
                "{\"clipIds\":[\"not-a-uuid\",\"x\"]}", "{\"clipIds\":[],\"crossfadeMs\":\"long\"}"}) {
            merge(alice, bad).andExpect(status().isBadRequest());
        }
        assertThat(count("edit_jobs")).isZero();
    }

    @Test
    void theCrossfadeIsZeroToFiveSecondsAndTwoClipsMustFitIt() throws Exception {
        UUID a = done();
        UUID b = done();
        merge(alice, body(-1, a, b)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MERGE_INVALID_CROSSFADE"));
        merge(alice, body(5001, a, b)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MERGE_INVALID_CROSSFADE"));
        merge(alice, body(5000, a, b)).andExpect(status().isAccepted());   // 10 s clips: exactly twice the crossfade

        UUID shortOne = done();
        jdbc.sql("UPDATE clips SET output_duration_ms = 3999 WHERE id = :c").param("c", shortOne).update();
        merge(alice, body(2000, a, shortOne)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MERGE_CLIP_TOO_SHORT_FOR_CROSSFADE"));
        jdbc.sql("UPDATE clips SET output_duration_ms = 4000 WHERE id = :c").param("c", shortOne).update();
        merge(alice, body(2000, a, shortOne)).andExpect(status().isAccepted());
    }

    @Test
    void theResultMayBeAtMostTwentyMinutes() throws Exception {
        UUID a = done();
        UUID b = done();
        jdbc.sql("UPDATE clips SET output_duration_ms = 600000 WHERE id IN (:a, :b)").param("a", a).param("b", b).update();
        UUID c = done();
        jdbc.sql("UPDATE clips SET output_duration_ms = 600000 WHERE id = :c").param("c", c).update();

        // 600 + 600 - 2 = 1198 s: allowed. Three of them: 1798 s: refused.
        merge(alice, body(null, a, b)).andExpect(status().isAccepted());
        merge(alice, body(null, a, b, c)).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MERGE_TOO_LONG"));
    }

    @Test
    void theNewClipCountsAgainstTheQuota() throws Exception {
        UUID a = done();
        UUID b = done();
        for (int i = 0; i < 8; i++) {
            done();   // ten clips now: the default limit
        }

        merge(alice, body(null, a, b)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));
        assertThat(count("clips")).isEqualTo(10);
        assertThat(count("edit_jobs")).isZero();
    }

    @Test
    void anInputCannotBeDeletedOrEditedWhileTheMergeIsWaiting() throws Exception {
        UUID a = done();
        UUID b = done();
        UUID merged = mergedId(merge(alice, body(null, a, b)).andExpect(status().isAccepted()));

        mvc.perform(delete("/api/v1/clips/" + a).header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_BUSY"));
        mvc.perform(post("/api/v1/clips/" + a + "/edits").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ops\":[{\"type\":\"VOLUME\",\"db\":3}]}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_BUSY"));
        assertThat(count("edit_jobs")).isEqualTo(1);
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", a).query(String.class).single()).isEqualTo("DONE");

        // when the merge is finished the inputs are free again, and deleting one keeps the merged clip
        jdbc.sql("UPDATE clips SET state = 'DONE', output_key = 'out/m', output_size_bytes = 10, done_at = now(), expires_at = now() WHERE id = :c")
                .param("c", merged).update();
        mvc.perform(delete("/api/v1/clips/" + a).header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT count(*) FROM clips WHERE id = :c").param("c", merged).query(Long.class).single()).isEqualTo(1);
        assertThat(count("clip_sources")).as("only the row of the deleted source is gone").isEqualTo(1);
    }

    private static UUID mergedId(ResultActions result) throws Exception {
        String response = result.andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(response).get("id").asString());
    }
}
