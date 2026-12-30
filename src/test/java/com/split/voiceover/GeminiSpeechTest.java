package com.split.voiceover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The request and the answer against a small local server that speaks like the documented API. */
class GeminiSpeechTest {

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

    private GeminiSpeech speech() {
        return new GeminiSpeech("http://127.0.0.1:" + server.getAddress().getPort() + "/v1beta", "test-key",
                JsonMapper.builder().build());
    }

    @Test
    void asksForAudioWithTheVoiceAndReturnsTheRawAudioOfAWav() {
        byte[] pcm = {1, 2, 3, 4};
        ByteBuffer wav = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes()).putInt(40).put("WAVE".getBytes()).put("fmt ".getBytes()).putInt(16).put(new byte[16])
                .put("data".getBytes()).putInt(4).put(pcm);
        answer = """
                {"steps":[{"type":"user_input"},
                          {"type":"model_output","content":[{"type":"audio","data":"%s"}]}]}
                """.formatted(Base64.getEncoder().encodeToString(wav.array()));

        assertThat(speech().synthesize("some-model", Voice.IAPETUS, "أهلا")).containsExactly(pcm);

        assertThat(key.get()).isEqualTo("test-key");
        assertThat(sent.get()).contains("\"model\":\"some-model\"", "\"voice\":\"Iapetus\"", "أهلا",
                "\"type\":\"audio\"").doesNotContain("test-key");
    }

    @Test
    void aQuotaRefusalIsToldApartFromAnyOtherFailure() {
        status = 429;
        assertThatThrownBy(() -> speech().synthesize("m", Voice.ACHIRD, "x"))
                .isInstanceOfSatisfying(SpeechService.SpeechException.class,
                        e -> assertThat(e.limitReached()).isTrue());

        status = 500;
        assertThatThrownBy(() -> speech().synthesize("m", Voice.ACHIRD, "x"))
                .isInstanceOfSatisfying(SpeechService.SpeechException.class,
                        e -> assertThat(e.limitReached()).isFalse());

        status = 200;
        answer = "{\"steps\":[]}";
        assertThatThrownBy(() -> speech().synthesize("m", Voice.ACHIRD, "x"))
                .isInstanceOf(SpeechService.SpeechException.class);
    }
}
