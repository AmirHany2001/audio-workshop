package com.split.voiceover;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Gemini text to speech. The key travels in a header, never in the address, and nothing here logs the text. */
@Component
class GeminiSpeech implements SpeechService {

    private final String baseUrl;
    private final String apiKey;
    private final JsonMapper json;

    GeminiSpeech(@Value("${app.voiceover.base-url}") String baseUrl,
            @Value("${app.voiceover.api-key:}") String apiKey, JsonMapper json) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey.strip();
        this.json = json;
    }

    @Override
    public boolean isConfigured() {
        return !apiKey.isEmpty();
    }

    @Override
    public byte[] synthesize(String model, Voice voice, String text) {
        Map<String, Object> body = Map.of(
                "model", model,
                "input", List.of(Map.of("type", "user_input",
                        "content", List.of(Map.of("type", "text", "text", text)))),
                "response_format", Map.of("type", "audio"),
                "generation_config", Map.of("speech_config", List.of(Map.of("voice", voice.serviceName()))));
        String answer;
        try {
            answer = client().post().uri("/interactions").contentType(MediaType.APPLICATION_JSON)
                    .body(json.writeValueAsString(body)).retrieve().body(String.class);
        } catch (HttpClientErrorException.TooManyRequests e) {
            throw new SpeechException("Quota reached", true);
        } catch (RestClientException e) {
            throw new SpeechException("Request failed: " + e.getClass().getSimpleName(), false);
        }
        return pcm(audioOf(answer));
    }

    /** The audio of the last "model_output" step. */
    private byte[] audioOf(String answer) {
        String data = null;
        try {
            for (JsonNode step : json.readTree(answer == null ? "{}" : answer).path("steps")) {
                if (!"model_output".equals(step.path("type").asString(""))) {
                    continue;
                }
                for (JsonNode content : step.path("content")) {
                    if ("audio".equals(content.path("type").asString(""))) {
                        data = content.path("data").asString("");
                    }
                }
            }
            if (data == null || data.isEmpty()) {
                throw new SpeechException("The answer holds no audio", false);
            }
            return Base64.getDecoder().decode(data);
        } catch (JacksonException | IllegalArgumentException e) {
            throw new SpeechException("The answer cannot be read", false);
        }
    }

    /** A WAV answer (the default) loses its header: the pieces are joined as raw audio. */
    private static byte[] pcm(byte[] audio) {
        if (audio.length < 12 || !"RIFF".equals(new String(audio, 0, 4))) {
            return audio;
        }
        int at = 12;
        while (at + 8 <= audio.length) {
            int size = (audio[at + 4] & 0xff) | (audio[at + 5] & 0xff) << 8 | (audio[at + 6] & 0xff) << 16
                    | (audio[at + 7] & 0xff) << 24;
            if ("data".equals(new String(audio, at, 4))) {
                int end = size < 0 || size > audio.length - at - 8 ? audio.length : at + 8 + size;
                return Arrays.copyOfRange(audio, at + 8, end);
            }
            if (size < 0 || size > audio.length) {
                break;
            }
            at += 8 + size + (size & 1);
        }
        throw new SpeechException("The answer is a WAV file without audio", false);
    }

    private RestClient client() {
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofMinutes(5));
        return RestClient.builder().baseUrl(baseUrl).requestFactory(factory).defaultHeader("x-goog-api-key", apiKey)
                .build();
    }
}
