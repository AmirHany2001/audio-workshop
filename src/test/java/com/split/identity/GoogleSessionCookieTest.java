package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.split.support.PostgresTestConfig;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** A real server (MockMvc does not apply the container's cookie settings): the OAuth session cookie is locked down. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"app.google.client-id=test-client-id", "app.google.client-secret=test-client-secret"})
@Import(PostgresTestConfig.class)
class GoogleSessionCookieTest {

    @LocalServerPort
    int port;

    @Test
    void oauthSessionCookieIsHttpOnlyLaxAndLimitedToTheOauthPath() throws Exception {
        HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/auth/oauth2/authorization/google")).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(302);
        String cookie = response.headers().allValues("Set-Cookie").stream()
                .filter(c -> c.startsWith("JSESSIONID=")).findFirst().orElseThrow();
        assertThat(cookie).contains("Path=/api/v1/auth/oauth2").contains("HttpOnly").contains("SameSite=Lax");
    }

    @Test
    void normalApiCallsDoNotCreateASession() throws Exception {
        HttpClient client = HttpClient.newHttpClient();

        HttpResponse<String> response = client.send(HttpRequest.newBuilder(
                URI.create("http://localhost:" + port + "/api/v1/ping")).build(), HttpResponse.BodyHandlers.ofString());

        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(c -> c.startsWith("JSESSIONID"));
    }
}
