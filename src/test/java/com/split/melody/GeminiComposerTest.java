package com.split.melody;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The request and the answer against a small local server that speaks like the documented API. */
class GeminiComposerTest {

    private HttpServer server;
    private final AtomicReference<String> sent = new AtomicReference<>();
    private final AtomicReference<String> key = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String answer = "";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1beta/interactions", exchange -> {
            sent.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            key.set(exchange.getRequestHeaders().getFirst("x-goog-api-key"));
            byte[] body = answer.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private GeminiComposer composer() {
        return new GeminiComposer("http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta", "test-key",
                JsonMapper.builder().build());
    }

    private static final Choices ASKED = new Choices(Choices.Mood.AUTO, Choices.Speed.SLOW, Choices.Style.AUTO,
            Choices.Instrument.AUTO, Choices.Maqam.AUTO);

    private String answerWith(String score) {
        return JsonMapper.builder().build().writeValueAsString(java.util.Map.of("steps", java.util.List.of(
                java.util.Map.of("type", "model_output",
                        "content", java.util.List.of(java.util.Map.of("type", "text", "text", score))))));
    }

    @Test
    void readsTheNotesAndKeepsWhatThePersonChose() {
        answer = answerWith("""
                {"mood":"CALM","speed":"FAST","style":"CHURCH","instrument":"NAY","maqam":"KURD",
                 "lines":[{"notes":[{"syllable":"a","degree":1,"beats":2},{"syllable":"b","degree":3,"beats":2}]}]}
                """);

        Score score = composer().compose("some-model", "كلمات", ASKED);

        assertThat(score.choices()).isEqualTo(new Choices(Choices.Mood.CALM, Choices.Speed.SLOW, Choices.Style.CHURCH,
                Choices.Instrument.NAY, Choices.Maqam.KURD));
        assertThat(score.lines()).containsExactly(
                java.util.List.of(new Score.Note(1, 2, "a", true), new Score.Note(3, 2, "b", true)));
        assertThat(key.get()).isEqualTo("test-key");
        assertThat(sent.get()).contains("\"model\":\"some-model\"", "application/json", "كلمات", "speed: SLOW")
                .doesNotContain("test-key");
    }

    @Test
    void anUnusableAnswerAndAQuotaRefusalAreFailures() {
        answer = answerWith("not json");
        assertThatThrownBy(() -> composer().compose("m", "x", ASKED))
                .isInstanceOfSatisfying(Composer.ComposerException.class,
                        e -> assertThat(e.limitReached()).isFalse());

        status = 429;
        assertThatThrownBy(() -> composer().compose("m", "x", ASKED))
                .isInstanceOfSatisfying(Composer.ComposerException.class,
                        e -> assertThat(e.limitReached()).isTrue());
    }
}
