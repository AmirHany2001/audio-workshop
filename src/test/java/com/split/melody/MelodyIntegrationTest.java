package com.split.melody;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.util.List;
import java.util.Map;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.json.JsonMapper;

/** The whole melody through HTTP, PostgreSQL, storage and the real FFmpeg. Only the composer is faked. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class MelodyIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final Choices USED = new Choices(Choices.Mood.JOYFUL, Choices.Speed.FAST, Choices.Style.EASTERN,
            Choices.Instrument.OUD, Choices.Maqam.RAST);
    private static final Score SCORE =
            new Score(USED, List.of(List.of(new Score.Note(1, 2, "كل", false), new Score.Note(3, 2, "مة", true))));

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    MelodyRunner runner;
    @MockitoBean
    Composer composer;

    String alice;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.sql("DELETE FROM melodies").update();
        jdbc.sql("DELETE FROM voiceovers").update();
        jdbc.sql("DELETE FROM separations").update();
        jdbc.sql("DELETE FROM clips").update();
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES ('alice@example.com', :h, now())")
                .param("h", encoder.encode(PASSWORD)).update();
        String body = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"alice@example.com\",\"password\":\"%s\"}".formatted(PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        alice = JsonMapper.builder().build().readTree(body).get("accessToken").asString();
        when(composer.isConfigured()).thenReturn(true);
        doReturn(SCORE).when(composer).compose(anyString(), anyString(), any());
    }

    private ResultActions start(String lyrics) throws Exception {
        return mvc.perform(post("/api/v1/melodies").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                .contentType(MediaType.APPLICATION_JSON).content(JsonMapper.builder().build().writeValueAsString(
                        Map.of("lyrics", lyrics, "mood", "AUTO", "speed", "AUTO", "style", "AUTO",
                                "instrument", "AUTO", "maqam", "RAST"))));
    }

    private UUID started(String lyrics) throws Exception {
        String body = start(lyrics).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asString());
    }

    private ResultActions overview() throws Exception {
        return mvc.perform(get("/api/v1/melodies").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice));
    }

    private String state(UUID id) {
        return jdbc.sql("SELECT state || coalesce('/' || error_code, '') FROM melodies WHERE id = :id")
                .param("id", id).query(String.class).single();
    }

    @Test
    void lyricsBecomeAClipWithWhatWasUsedAndTheLyricsAreForgotten() throws Exception {
        UUID id = started("على الأرض أنا عايش متغرب");

        runner.process(id);

        assertThat(state(id)).isEqualTo("DONE");
        assertThat(jdbc.sql("SELECT count(*) FROM melodies WHERE lyrics IS NULL").query(Long.class).single()).isOne();
        // the count-in, two bars of melody and breath, one bar after and two beats to ring out, at 126 a minute
        assertThat(jdbc.sql("""
                SELECT c.title || '/' || c.state || '/' || (c.output_duration_ms BETWEEN 8400 AND 8700)
                FROM clips c JOIN melodies m ON m.clip_id = c.id
                """).query(String.class).single()).isEqualTo("♪ على الأرض أنا عايش متغرب/DONE/true");
        overview().andExpect(jsonPath("$.items[0].choices.speed").value("FAST"))
                .andExpect(jsonPath("$.items[0].choices.instrument").value("OUD"))
                .andExpect(jsonPath("$.remainingToday").value(4))
                // the first syllable comes after four beats of count-in, the second two beats later
                .andExpect(jsonPath("$.items[0].words[0][0].text").value("كل"))
                .andExpect(jsonPath("$.items[0].words[0][0].startMs").value(1905))
                .andExpect(jsonPath("$.items[0].words[0][1].startMs").value(2857))
                .andExpect(jsonPath("$.items[0].words[0][1].wordEnd").value(true));
    }

    @Test
    void theSyllablesGoWithTheClip() throws Exception {
        runner.process(started("كلمة"));

        jdbc.sql("UPDATE clips SET state = 'DELETED'").update();
        overview().andExpect(jsonPath("$.items[0].words").isEmpty());

        jdbc.sql("DELETE FROM clips").update();
        assertThat(jdbc.sql("SELECT count(*) FROM melodies WHERE words IS NULL").query(Long.class).single()).isOne();
    }

    @Test
    void theNextModelIsTriedAndWhenAllFailNothingIsCounted() throws Exception {
        doThrow(new Composer.ComposerException("Quota reached", true)).when(composer)
                .compose(eq("gemini-helium"), anyString(), any());
        UUID id = started("كلمات");
        runner.process(id);
        assertThat(state(id)).isEqualTo("DONE");

        doThrow(new Composer.ComposerException("Quota reached", true)).when(composer)
                .compose(anyString(), anyString(), any());
        UUID failed = started("كلمات");
        runner.process(failed);
        assertThat(state(failed)).isEqualTo("FAILED/SERVICE_LIMIT");
        overview().andExpect(jsonPath("$.remainingToday").value(4));
    }

    @Test
    void theLimitsAreChecked() throws Exception {
        start("a".repeat(1_001)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("MELODY_TEXT_INVALID"));
        jdbc.sql("UPDATE users SET daily_melodies_override = 1").update();
        UUID first = started("a");
        start("b").andExpect(status().isConflict());
        runner.process(first);
        start("b").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("MELODY_DAILY_LIMIT"));
    }

    @Test
    void withoutAKeyTheFeatureIsOffAndItNeedsASignIn() throws Exception {
        when(composer.isConfigured()).thenReturn(false);

        start("كلمات").andExpect(status().isServiceUnavailable());
        overview().andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/v1/melodies")).andExpect(status().isUnauthorized());
    }
}
