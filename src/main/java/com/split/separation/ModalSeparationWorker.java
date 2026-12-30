package com.split.separation;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * The worker in worker/app.py, on Modal. Its two routes are protected by a Modal proxy auth token, sent in the
 * Modal-Key and Modal-Secret headers. Without an address and a token the feature is simply off.
 */
@Component
class ModalSeparationWorker implements SeparationWorker {

    private final String url;
    private final String tokenId;
    private final String tokenSecret;

    ModalSeparationWorker(@Value("${app.separation.worker-url:}") String url,
            @Value("${app.separation.token-id:}") String tokenId,
            @Value("${app.separation.token-secret:}") String tokenSecret) {
        this.url = url.strip();
        this.tokenId = tokenId.strip();
        this.tokenSecret = tokenSecret.strip();
    }

    @Override
    public boolean isConfigured() {
        return !url.isEmpty() && !tokenId.isEmpty() && !tokenSecret.isEmpty();
    }

    @Override
    public String submit(SeparationMode mode, URI input, Map<String, URI> outputs) {
        Map<String, String> targets = new LinkedHashMap<>();
        outputs.forEach((stem, target) -> targets.put(stem, target.toString()));
        try {
            Submitted answer = client().post().uri("/jobs")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("mode", mode.name(), "input_url", input.toString(), "outputs", targets))
                    .retrieve().body(Submitted.class);
            if (answer == null || answer.jobId() == null || !answer.jobId().matches("[A-Za-z0-9_-]{1,100}")) {
                throw new WorkerException("The worker answered without a job id");
            }
            return answer.jobId();
        } catch (RestClientException e) {
            throw new WorkerException("Submit failed: " + e.getClass().getSimpleName());
        }
    }

    @Override
    public Progress poll(String jobId) {
        try {
            Status answer = client().get().uri("/jobs/{id}", jobId).retrieve().body(Status.class);
            if (answer == null || answer.status() == null) {
                throw new WorkerException("The worker answered without a status");
            }
            Map<String, Stem> stems = new LinkedHashMap<>();
            if (answer.stems() != null) {
                answer.stems().forEach((name, stem) -> stems.put(name, new Stem(stem.bytes(), stem.durationMs())));
            }
            return new Progress(answer.status(), stems, answer.error());
        } catch (RestClientException e) {
            throw new WorkerException("Status failed: " + e.getClass().getSimpleName());
        }
    }

    private RestClient client() {
        JdkClientHttpRequestFactory factory =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(30));
        return RestClient.builder().baseUrl(url).requestFactory(factory)
                .defaultHeader("Modal-Key", tokenId).defaultHeader("Modal-Secret", tokenSecret).build();
    }

    private record Submitted(@JsonProperty("job_id") String jobId) {
    }

    private record Status(String status, Map<String, WireStem> stems, String error) {
    }

    private record WireStem(long bytes, @JsonProperty("duration_ms") int durationMs) {
    }
}
