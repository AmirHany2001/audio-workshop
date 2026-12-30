package com.split.voiceover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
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

/** The whole voiceover through HTTP, PostgreSQL, storage and the real FFmpeg. Only the speech service is faked. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class VoiceoverIntegrationTest {

    private static final String PASSWORD = "Correct-Horse-9-Battery";
    private static final String FIRST = "gemini-3.8-flash-tts";
    private static final String SECOND = "gemini-3.8-flash-lite-tts";
    /** One second of silence. */
    private static final byte[] SECOND_OF_AUDIO = new byte[48_000];

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;
    @Autowired
    PasswordEncoder encoder;
    @Autowired
    VoiceoverRunner runner;
    @MockitoBean
    SpeechService speech;

    String alice;

    @BeforeEach
    void setUp() throws Exception {
        jdbc.sql("DELETE FROM voiceovers").update();
        jdbc.sql("DELETE FROM voiceover_previews").update();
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
        when(speech.isConfigured()).thenReturn(true);
        doReturn(SECOND_OF_AUDIO).when(speech).synthesize(anyString(), any(), anyString());
    }

    private ResultActions start(String text) throws Exception {
        return mvc.perform(post("/api/v1/voiceovers").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonMapper.builder().build().writeValueAsString(Map.of("text", text, "voice", "ACHIRD"))));
    }

    private UUID started(String text) throws Exception {
        String body = start(text).andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonMapper.builder().build().readTree(body).get("id").asString());
    }

    private ResultActions overview() throws Exception {
        return mvc.perform(get("/api/v1/voiceovers").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice));
    }

    private String state(UUID id) {
        return jdbc.sql("SELECT state || coalesce('/' || error_code, '') FROM voiceovers WHERE id = :id")
                .param("id", id).query(String.class).single();
    }

    @Test
    void aTextBecomesAFinishedClipAndTheTextIsForgotten() throws Exception {
        UUID id = started("أهلا بيكم في برنامجنا");

        runner.process(id);

        assertThat(state(id)).isEqualTo("DONE");
        assertThat(jdbc.sql("SELECT script FROM voiceovers WHERE id = :id").param("id", id)
                .query((rs, n) -> String.valueOf(rs.getString(1))).single()).isEqualTo("null");
        assertThat(jdbc.sql("""
                SELECT c.title || '/' || c.state || '/' || (c.output_duration_ms = 1000)
                FROM clips c JOIN voiceovers v ON v.clip_id = c.id WHERE v.id = :id
                """).param("id", id).query(String.class).single()).isEqualTo("أهلا بيكم في برنامجنا/DONE/true");
        overview().andExpect(jsonPath("$.items[0].clipId").isNotEmpty())
                .andExpect(jsonPath("$.remainingChars").value(10_000 - 21))
                .andExpect(jsonPath("$.items[0].script").doesNotExist());
    }

    @Test
    void aLongTextIsSpokenInPiecesAndTheSecondModelTakesOverWhenTheFirstIsOutOfQuota() throws Exception {
        doThrow(new SpeechService.SpeechException("Quota reached", true)).when(speech)
                .synthesize(eq(FIRST), any(), anyString());
        doReturn(new byte[48_000 * 70]).when(speech).synthesize(eq(SECOND), any(), anyString());
        UUID id = started("جملة طويلة شوية هنا. ".repeat(300));

        runner.process(id);

        assertThat(state(id)).isEqualTo("DONE");
        verify(speech, times(1)).synthesize(eq(FIRST), any(), anyString());
        verify(speech, times(3)).synthesize(eq(SECOND), any(), anyString());
    }

    @Test
    void aFailureLeavesNoClipAndDoesNotCountAgainstTheDay() throws Exception {
        doThrow(new SpeechService.SpeechException("Quota reached", true)).when(speech)
                .synthesize(anyString(), any(), anyString());
        UUID limited = started("مرحبا");
        runner.process(limited);
        assertThat(state(limited)).isEqualTo("FAILED/SERVICE_LIMIT");

        doReturn(new byte[100]).when(speech).synthesize(anyString(), any(), anyString());
        UUID cutShort = started("جملة طويلة كفاية عشان متنفعش في جزء من الثانية");
        runner.process(cutShort);
        assertThat(state(cutShort)).isEqualTo("FAILED/SERVICE_ERROR");

        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Long.class).single()).isZero();
        overview().andExpect(jsonPath("$.remainingChars").value(10_000));
    }

    @Test
    void theLimitsAreChecked() throws Exception {
        start("a".repeat(10_001)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("VOICEOVER_TEXT_INVALID"));
        start("   ").andExpect(status().isBadRequest());

        UUID first = started("a".repeat(9_000));
        start("b").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VOICEOVER_ACTIVE"));
        jdbc.sql("UPDATE voiceovers SET state = 'DONE' WHERE id = :id").param("id", first).update();
        start("a".repeat(1_001)).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VOICEOVER_DAILY_LIMIT"));
        start("a".repeat(1_000)).andExpect(status().isAccepted());
    }

    @Test
    void theAdminsOwnNumberForAnAccountWinsButOneTextStaysAtTenThousand() throws Exception {
        jdbc.sql("UPDATE users SET daily_chars_override = 100").update();
        start("a".repeat(101)).andExpect(status().isTooManyRequests());
        overview().andExpect(jsonPath("$.maxChars").value(100)).andExpect(jsonPath("$.remainingChars").value(100));

        jdbc.sql("UPDATE users SET daily_chars_override = 50000").update();
        start("a".repeat(10_001)).andExpect(status().isUnprocessableContent());
        overview().andExpect(jsonPath("$.maxChars").value(10_000))
                .andExpect(jsonPath("$.remainingChars").value(50_000));
    }

    private ResultActions preview(String text) throws Exception {
        return mvc.perform(post("/api/v1/voiceovers/preview").header(HttpHeaders.AUTHORIZATION, "Bearer " + alice)
                .contentType(MediaType.APPLICATION_JSON)
                .content(JsonMapper.builder().build().writeValueAsString(Map.of("text", text, "voice", "IAPETUS"))));
    }

    @Test
    void aSampleReadsTheFirstWordsWithoutCostingCharactersAndIsCounted() throws Exception {
        String text = "كلمة ".repeat(100);

        byte[] wav = preview(text).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();

        assertThat(wav).hasSize(44 + SECOND_OF_AUDIO.length).startsWith("RIFF".getBytes());
        verify(speech).synthesize(SECOND, Voice.IAPETUS, "كلمة ".repeat(20).strip());
        overview().andExpect(jsonPath("$.remainingChars").value(10_000)).andExpect(jsonPath("$.previewsLeft").value(4));
        assertThat(jdbc.sql("SELECT count(*) FROM clips").query(Long.class).single()).isZero();

        for (int i = 0; i < 4; i++) {
            preview(text).andExpect(status().isOk());
        }
        preview(text).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("VOICEOVER_PREVIEW_LIMIT"));
    }

    @Test
    void aFailedSampleIsNotCounted() throws Exception {
        doThrow(new SpeechService.SpeechException("Quota reached", true)).when(speech)
                .synthesize(anyString(), any(), anyString());

        preview("مرحبا").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("VOICEOVER_PREVIEW_FAILED"));

        overview().andExpect(jsonPath("$.previewsLeft").value(5));
    }

    @Test
    void withoutAKeyTheFeatureIsOffAndItNeedsASignIn() throws Exception {
        when(speech.isConfigured()).thenReturn(false);

        start("مرحبا").andExpect(status().isServiceUnavailable());
        overview().andExpect(jsonPath("$.available").value(false));
        mvc.perform(get("/api/v1/voiceovers")).andExpect(status().isUnauthorized());
    }
}
