package com.split.mail;

import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * Production adapter: Resend over HTTPS (port 443, which hosts do not block, unlike SMTP).
 * POST /emails with a Bearer key. Errors are classified so the outbox knows what to do:
 * 429 and 5xx and network problems can be retried; other 4xx (bad key, bad address, unverified domain) cannot.
 * Messages never contain the response body, the recipient or the key.
 */
class ResendMailSender implements MailSender {

    private final RestClient client;
    private final String apiKey;
    private final String from;

    ResendMailSender(RestClient client, String apiKey, String from) {
        this.client = client;
        this.apiKey = apiKey;
        this.from = from;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public void send(MailMessage message) {
        Map<String, Object> body = Map.of(
                "from", from,
                "to", List.of(message.to()),
                "subject", message.subject(),
                "text", message.text());
        try {
            client.post().uri("/emails")
                    .header("Authorization", "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException e) {
            HttpStatusCode status = e.getStatusCode();
            boolean retryable = status.value() == 429 || status.value() == 408;
            throw new MailSendException("Resend answered " + status.value(), retryable, e);
        } catch (RestClientException e) {
            // 5xx, timeouts, connection problems: try again later.
            throw new MailSendException("Resend call failed: " + e.getClass().getSimpleName(), true, e);
        }
    }
}
