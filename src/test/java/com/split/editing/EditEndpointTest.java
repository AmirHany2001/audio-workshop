package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** POST /clips/{id}/edits through the whole stack: security, validation, queue, PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class EditEndpointTest {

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

    private ResultActions edit(String token, UUID clip, String body, String language) throws Exception {
        var request = post("/api/v1/clips/" + clip + "/edits").contentType(MediaType.APPLICATION_JSON).content(body);
        if (token != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        }
        if (language != null) {
            request.header(HttpHeaders.ACCEPT_LANGUAGE, language);
        }
        return mvc.perform(request);
    }

    private ResultActions edit(String token, UUID clip, String body) throws Exception {
        return edit(token, clip, body, null);
    }

    private static String trim(long start, long end) {
        return "{\"ops\":[{\"type\":\"TRIM\",\"startMs\":%d,\"endMs\":%d}]}".formatted(start, end);
    }

    private UUID uploaded() {
        return JobTestSupport.clip(jdbc, aliceId, "UPLOADED");
    }

    private long jobs() {
        return jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single();
    }

    @Test
    void aTrimIsAcceptedAndQueued() throws Exception {
        UUID clip = uploaded();

        edit(alice, clip, trim(2000, 5000)).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(clip.toString())).andExpect(jsonPath("$.state").value("QUEUED"))
                .andExpect(jsonPath("$.sourceKey").doesNotExist());

        assertThat(jobs()).isEqualTo(1);
        String ops = jdbc.sql("SELECT ops::text FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
        assertThat(ops).contains("TRIM").contains("2000").contains("5000");
        assertThat(jdbc.sql("SELECT ops_version FROM clips WHERE id = :c").param("c", clip).query(Integer.class)
                .single()).isEqualTo(1);
    }

    @Test
    void emptyOperationsMeanConvertOnly() throws Exception {
        UUID clip = uploaded();

        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isAccepted()).andExpect(jsonPath("$.state").value("QUEUED"));
        assertThat(jobs()).isEqualTo(1);
    }

    @Test
    void noTokenIsRefused() throws Exception {
        edit(null, uploaded(), "{\"ops\":[]}").andExpect(status().isUnauthorized());
        assertThat(jobs()).isZero();
    }

    @Test
    void someoneElsesClipLooksMissing() throws Exception {
        UUID clip = uploaded();

        edit(bob, clip, "{\"ops\":[]}").andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("CLIP_NOT_FOUND"));
        edit(alice, UUID.randomUUID(), "{\"ops\":[]}").andExpect(status().isNotFound());
        assertThat(jobs()).isZero();
    }

    @Test
    void aSecondSubmitIsRefusedWhileTheFirstIsWaiting() throws Exception {
        UUID clip = uploaded();
        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isAccepted());

        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_NOT_READY"));
        assertThat(jobs()).isEqualTo(1);
    }

    @Test
    void aClipThatIsStillWorkingCannotBeEdited() throws Exception {
        for (String state : new String[] {"PENDING_UPLOAD", "PROCESSING", "QUEUED"}) {
            UUID clip = JobTestSupport.clip(jdbc, aliceId, state);
            edit(alice, clip, "{\"ops\":[]}").andExpect(status().isConflict());
        }
        assertThat(jobs()).isZero();
    }

    @Test
    void badRangesAre422WithTheRuleNamed() throws Exception {
        UUID clip = uploaded();   // 10 seconds long
        record Case(String body, String code) { }
        for (Case c : new Case[] {
                new Case(trim(-1, 5000), "EDIT_INVALID_RANGE"),
                new Case(trim(5000, 5000), "EDIT_INVALID_RANGE"),
                new Case(trim(6000, 5000), "EDIT_INVALID_RANGE"),
                new Case(trim(0, 10_001), "EDIT_INVALID_RANGE"),
                new Case(trim(0, 999), "EDIT_TOO_SHORT"),
                new Case("{\"ops\":[{\"type\":\"TRIM\",\"startMs\":0,\"endMs\":2000},"
                        + "{\"type\":\"TRIM\",\"startMs\":3000,\"endMs\":5000}]}", "EDIT_DUPLICATE_OPERATION")}) {
            edit(alice, clip, c.body()).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value(c.code()));
        }
        assertThat(jobs()).as("nothing was queued").isZero();
        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo("UPLOADED");
    }

    @Test
    void tooManyOperationsIs422() throws Exception {
        String one = "{\"type\":\"TRIM\",\"startMs\":0,\"endMs\":2000}";
        String body = "{\"ops\":[" + String.join(",", java.util.Collections.nCopies(15, one)) + "]}";

        edit(alice, uploaded(), body).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EDIT_TOO_MANY_OPERATIONS"));
    }

    @Test
    void theMessageIsInTheRequestedLanguage() throws Exception {
        UUID clip = uploaded();

        String english = edit(alice, clip, trim(0, 999), "en").andReturn().getResponse().getContentAsString();
        String arabic = edit(alice, clip, trim(0, 999), "ar").andReturn().getResponse().getContentAsString();

        var mapper = JsonMapper.builder().build();
        String en = mapper.readTree(english).get("message").asString();
        String ar = mapper.readTree(arabic).get("message").asString();
        assertThat(en).contains("one second");
        assertThat(ar).isNotEqualTo(en).containsPattern("[\\u0600-\\u06FF]");
    }

    @Test
    void malformedRequestsAre400() throws Exception {
        UUID clip = uploaded();
        for (String body : new String[] {
                "", "not json", "{}", "{\"ops\":null}", "{\"ops\":[null]}",
                "{\"ops\":[{\"type\":\"FLANGER\"}]}",
                "{\"ops\":[{\"startMs\":0,\"endMs\":2000}]}",
                "{\"ops\":[{\"type\":\"TRIM\",\"startMs\":\"abc\",\"endMs\":2000}]}",
                "{\"ops\":[{\"type\":\"TRIM\",\"startMs\":0,\"endMs\":99999999999999999999999}]}"}) {
            edit(alice, clip, body).andExpect(status().isBadRequest());
        }
        assertThat(jobs()).isZero();
    }

    @Test
    void aFinishedClipCanBeEditedAgainAndKeepsItsResultUntilTheNewOneExists() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");   // result: out/x, 100 bytes, 10 s

        edit(alice, clip, trim(1000, 4000)).andExpect(status().isAccepted()).andExpect(jsonPath("$.state").value("QUEUED"));

        var row = jdbc.sql("SELECT source_key, output_key, source_duration_ms, quota_bytes FROM clips WHERE id = :c")
                .param("c", clip).query((rs, n) -> rs.getString(1) + "|" + rs.getString(2) + "|" + rs.getInt(3) + "|"
                        + rs.getLong(4)).single();
        String[] parts = row.split("\\|");
        assertThat(parts[0]).as("the old result is the new source").isEqualTo("out/x");
        assertThat(parts[1]).as("and it is still the result").isEqualTo("out/x");
        assertThat(parts[2]).isEqualTo("10000");
        assertThat(Long.parseLong(parts[3])).as("old result plus room for the new one").isGreaterThan(100);
        assertThat(jobs()).isEqualTo(1);
    }

    @Test
    void anotherEditNeedsRoomInTheQuota() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        jdbc.sql("UPDATE users SET max_bytes_override = 200 WHERE id = :u").param("u", aliceId).update();

        edit(alice, clip, trim(1000, 4000)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo("DONE");
        assertThat(jobs()).isZero();
    }

    @Test
    void theClipDetailShowsTheProgress() throws Exception {
        UUID clip = uploaded();
        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isAccepted());

        mvc.perform(get("/api/v1/clips/" + clip).header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("QUEUED"));
    }

    @Test
    void aFailedClipCanBeRetriedFromItsKeptSource() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "FAILED");
        jdbc.sql("UPDATE clips SET quota_bytes = 0, error_code = 'EDIT_FAILED' WHERE id = :c").param("c", clip).update();

        edit(alice, clip, trim(1000, 4000)).andExpect(status().isAccepted()).andExpect(jsonPath("$.state").value("QUEUED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist());

        var row = jdbc.sql("SELECT quota_bytes, error_code FROM clips WHERE id = :c").param("c", clip)
                .query((rs, n) -> rs.getLong(1) + "|" + rs.getString(2)).single();
        assertThat(Long.parseLong(row.split("\\|")[0])).as("room is reserved again").isGreaterThan(0);
        assertThat(jobs()).isEqualTo(1);
    }

    @Test
    void aFailedClipWhoseSourceIsGoneCannotBeRetried() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "FAILED");
        jdbc.sql("UPDATE clips SET source_key = NULL WHERE id = :c").param("c", clip).update();

        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CLIP_NOT_READY"));
        assertThat(jobs()).isZero();
    }

    @Test
    void retryingAFailedClipNeedsRoomInTheQuotaAgain() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "FAILED");
        jdbc.sql("UPDATE clips SET quota_bytes = 0 WHERE id = :c").param("c", clip).update();
        jdbc.sql("UPDATE users SET max_bytes_override = 100 WHERE id = :u").param("u", aliceId).update();

        edit(alice, clip, "{\"ops\":[]}").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("QUOTA_EXCEEDED"));

        assertThat(jdbc.sql("SELECT state FROM clips WHERE id = :c").param("c", clip).query(String.class).single())
                .isEqualTo("FAILED");
        assertThat(jobs()).isZero();
    }

    // ---- speed, fade, volume, normalize ----------------------------------------------------------------------------

    private static String ops(String... items) {
        return "{\"ops\":[" + String.join(",", items) + "]}";
    }

    @Test
    void everyOperationKindIsAcceptedAndStoredWithItsType() throws Exception {
        UUID clip = uploaded();   // 10 s

        edit(alice, clip, ops("{\"type\":\"NORMALIZE\"}", "{\"type\":\"VOLUME\",\"db\":-3.5}",
                "{\"type\":\"FADE\",\"inMs\":500,\"outMs\":1000}", "{\"type\":\"SPEED\",\"factor\":1.25}",
                "{\"type\":\"TRIM\",\"startMs\":1000,\"endMs\":9000}")).andExpect(status().isAccepted());

        String stored = jdbc.sql("SELECT ops::text FROM clips WHERE id = :c").param("c", clip).query(String.class).single();
        assertThat(stored).contains("\"NORMALIZE\"", "\"VOLUME\"", "\"FADE\"", "\"SPEED\"", "\"TRIM\"", "1.25", "-3.5");
    }

    @Test
    void badNewOperationsAreRefusedWithTheRuleNamed() throws Exception {
        UUID clip = uploaded();
        record Case(String body, String code) {
        }
        for (Case c : new Case[] {
                new Case(ops("{\"type\":\"SPEED\",\"factor\":2.5}"), "EDIT_INVALID_SPEED"),
                new Case(ops("{\"type\":\"SPEED\",\"factor\":0.1}"), "EDIT_INVALID_SPEED"),
                new Case(ops("{\"type\":\"FADE\",\"inMs\":0,\"outMs\":0}"), "EDIT_INVALID_FADE"),
                new Case(ops("{\"type\":\"FADE\",\"inMs\":6000,\"outMs\":6000}"), "EDIT_INVALID_FADE"),
                new Case(ops("{\"type\":\"VOLUME\",\"db\":25}"), "EDIT_INVALID_VOLUME"),
                new Case(ops("{\"type\":\"PITCH\",\"semitones\":13}"), "EDIT_INVALID_PITCH"),
                new Case(ops("{\"type\":\"LOOP\",\"times\":1}"), "EDIT_INVALID_LOOP"),
                new Case(ops("{\"type\":\"EQ\",\"gainsDb\":[1,2,3]}"), "EDIT_INVALID_EQ"),
                new Case(ops("{\"type\":\"ECHO\",\"delayMs\":10,\"decay\":0.5}"), "EDIT_INVALID_ECHO"),
                new Case(ops("{\"type\":\"SPEED\",\"factor\":1.2}", "{\"type\":\"SPEED\",\"factor\":1.5}"),
                        "EDIT_DUPLICATE_OPERATION")}) {
            edit(alice, clip, c.body()).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.code").value(c.code()));
        }
        assertThat(jobs()).isZero();
    }

    @Test
    void anUnknownKindOrAWrongTypeOfNumberIsA400() throws Exception {
        UUID clip = uploaded();

        edit(alice, clip, ops("{\"type\":\"FLANGER\"}")).andExpect(status().isBadRequest());   // not built (yet)
        edit(alice, clip, ops("{\"type\":\"SPEED\",\"factor\":\"fast\"}")).andExpect(status().isBadRequest());
        edit(alice, clip, ops("{\"type\":\"SPEED\"}")).andExpect(status().isBadRequest());   // the number is missing
        assertThat(jobs()).isZero();
    }
}
