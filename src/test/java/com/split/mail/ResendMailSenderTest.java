package com.split.mail;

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
import org.springframework.web.client.RestClient;

/** The Resend adapter against a small fake HTTP server (the real service is never called from tests). */
class ResendMailSenderTest {

    private HttpServer server;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private volatile int answer = 200;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] reply = "{\"message\":\"secret details\"}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(answer, reply.length);
            exchange.getResponseBody().write(reply);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private ResendMailSender sender() {
        RestClient client = RestClient.builder().baseUrl("http://127.0.0.1:" + server.getAddress().getPort()).build();
        return new ResendMailSender(client, "re_test_key", "App <no-reply@example.test>");
    }

    private static final MailMessage MESSAGE = new MailMessage("user@example.com", "Hello", "Body text");

    @Test
    void sendsTheMailWithBearerKeyToTheEmailsEndpoint() {
        sender().send(MESSAGE);

        assertThat(path.get()).isEqualTo("/emails");
        assertThat(authorization.get()).isEqualTo("Bearer re_test_key");
        assertThat(body.get()).contains("\"to\":[\"user@example.com\"]").contains("\"subject\":\"Hello\"")
                .contains("\"text\":\"Body text\"").contains("no-reply@example.test");
    }

    @Test
    void rejectionByTheProviderIsNotRetryable() {
        answer = 422;

        assertThatThrownBy(() -> sender().send(MESSAGE))
                .isInstanceOfSatisfying(MailSendException.class, e -> assertThat(e.isRetryable()).isFalse())
                .hasMessage("Resend answered 422");   // no response body, no address, no key in the message
    }

    @Test
    void badKeyIsNotRetryable() {
        answer = 401;

        assertThatThrownBy(() -> sender().send(MESSAGE))
                .isInstanceOfSatisfying(MailSendException.class, e -> assertThat(e.isRetryable()).isFalse());
    }

    @Test
    void rateLimitAndServerErrorsAreRetryable() {
        answer = 429;
        assertThatThrownBy(() -> sender().send(MESSAGE))
                .isInstanceOfSatisfying(MailSendException.class, e -> assertThat(e.isRetryable()).isTrue());

        answer = 503;
        assertThatThrownBy(() -> sender().send(MESSAGE))
                .isInstanceOfSatisfying(MailSendException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void connectionFailureIsRetryable() {
        server.stop(0);

        assertThatThrownBy(() -> sender().send(MESSAGE))
                .isInstanceOfSatisfying(MailSendException.class, e -> assertThat(e.isRetryable()).isTrue());
    }

    @Test
    void toStringOfAMessageHidesTheAddressAndText() {
        assertThat(MESSAGE.toString()).doesNotContain("user@example.com").doesNotContain("Body text");
    }
}
