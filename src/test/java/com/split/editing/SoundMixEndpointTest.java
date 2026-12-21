package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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

/** The sound library endpoints, and a mix that uses a ready-made sound. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class SoundMixEndpointTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;

    private long aliceId;
    private String alice;

    @BeforeEach
    void setUp() throws Exception {
        JobTestSupport.clean(jdbc);
        jdbc.sql("UPDATE sound_effects SET active = TRUE").update();
        aliceId = jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('alice@example.com', :h, now()) RETURNING id")
                .param("h", encoder.encode(PASSWORD)).query(Long.class).single();
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        alice = JsonMapper.builder().build().readTree(body).get("accessToken").asString();
    }

    private UUID sound(String slug) {
        return jdbc.sql("SELECT id FROM sound_effects WHERE slug = :s").param("s", slug).query(UUID.class).single();
    }

    private ResultActions mix(String body) throws Exception {
        return mvc.perform(post("/api/v1/clips/mix").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    void theListNeedsASignedInUserAndIsNamedInTheirLanguage() throws Exception {
        mvc.perform(get("/api/v1/sounds")).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/sounds").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(37))
                .andExpect(jsonPath("$[?(@.slug=='door-close-1')].name").value("Door closes"))
                .andExpect(jsonPath("$[0].durationMs").isNumber());
        mvc.perform(get("/api/v1/sounds").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                        .header(HttpHeaders.ACCEPT_LANGUAGE, "ar"))
                .andExpect(jsonPath("$[?(@.slug=='door-close-1')].name").value("باب بيتقفل"));
    }

    @Test
    void aSoundThatIsNotActiveIsHidden() throws Exception {
        UUID id = sound("bell");
        jdbc.sql("UPDATE sound_effects SET active = FALSE WHERE slug = 'bell'").update();

        mvc.perform(get("/api/v1/sounds").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(jsonPath("$.length()").value(36));
        mvc.perform(get("/api/v1/sounds/" + id + "/audio").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SOUND_NOT_FOUND"));
    }

    @Test
    void theAudioIsAnMp3() throws Exception {
        byte[] bytes = mvc.perform(get("/api/v1/sounds/" + sound("coins") + "/audio").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice))
                .andExpect(status().isOk()).andExpect(content().contentType("audio/mpeg")).andReturn().getResponse().getContentAsByteArray();
        assertThat(bytes.length).isGreaterThan(1000);
        mvc.perform(get("/api/v1/sounds/" + sound("coins") + "/audio")).andExpect(status().isUnauthorized());
    }

    @Test
    void aMixOfAClipAndASoundIsQueuedWithTheSoundAsASource() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");   // 10 s
        UUID door = sound("door-close-1");
        int soundMs = jdbc.sql("SELECT duration_ms FROM sound_effects WHERE slug = 'door-close-1'").query(Integer.class).single();

        String response = mix("{\"inputs\":[{\"clipId\":\"" + clip + "\"},{\"soundId\":\"" + door + "\",\"gain\":0.8,\"startMs\":9800}]}")
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();

        UUID mixed = UUID.fromString(JsonMapper.builder().build().readTree(response).get("id").asString());
        var rows = jdbc.sql("SELECT coalesce(source_clip_id::text,'-') || '|' || coalesce(source_sound_id::text,'-') || '|' || gain || '|' || start_offset_ms FROM clip_sources WHERE derived_clip_id = :d ORDER BY position")
                .param("d", mixed).query(String.class).list();
        assertThat(rows).containsExactly(clip + "|-|1.00|0", "-|" + door + "|0.80|9800");
        assertThat(jdbc.sql("SELECT title FROM clips WHERE id = :c").param("c", mixed).query(String.class).single())
                .contains("Door closes");
        assertThat(soundMs).isPositive();
    }

    @Test
    void aMixOfOnlySoundsOrWithAnUnknownSoundIsRefused() throws Exception {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        mix("{\"inputs\":[{\"soundId\":\"" + sound("bell") + "\"},{\"soundId\":\"" + sound("coins") + "\"}]}")
                .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("MIX_INVALID_INPUTS"));
        mix("{\"inputs\":[{\"clipId\":\"" + clip + "\"},{\"soundId\":\"" + UUID.randomUUID() + "\"}]}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("SOUND_NOT_FOUND"));
        jdbc.sql("UPDATE sound_effects SET active = FALSE WHERE slug = 'bell'").update();
        mix("{\"inputs\":[{\"clipId\":\"" + clip + "\"},{\"soundId\":\"" + sound("bell") + "\"}]}").andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT count(*) FROM edit_jobs").query(Long.class).single()).isZero();
    }

    @Test
    void aSourceRowCannotHaveBothOrNeither() {
        UUID clip = JobTestSupport.clip(jdbc, aliceId, "DONE");
        UUID derived = JobTestSupport.clip(jdbc, aliceId, "DONE");
        for (String cols : new String[] {"NULL, NULL", ":c, :s"}) {
            org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                    () -> jdbc.sql("INSERT INTO clip_sources (derived_clip_id, position, source_clip_id, source_sound_id) VALUES (:d, 0, "
                            + cols + ")").param("d", derived).param("c", clip).param("s", sound("bell")).update());
        }
    }
}
