package com.split.platform;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Spring turns the leftmost X-Forwarded-For entry into remoteAddr, so a client that reaches the API directly can
 * invent a new "address" on every request and never empty its per-address bucket. The global bucket is the answer:
 * it counts all addresses together and ignores headers. Own context: the global limit here is small (4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
@TestPropertySource(properties = {"app.rate-limit.auth-per-minute=2", "app.rate-limit.global-auth-per-minute=4"})
class RateLimitBackstopIntegrationTest {

    @Autowired
    MockMvc mvc;

    private ResultActions login(String forwardedFor) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .header("X-Forwarded-For", forwardedFor)
                .content("{\"email\":\"bs-%d@example.com\",\"password\":\"x\"}".formatted(System.nanoTime())));
    }

    @Test
    void aForgedForwardedForGivesAFreshPerAddressBucketButNotAFreshGlobalOne() throws Exception {
        // Four requests, each claiming a different origin: the per-address limit (2) never triggers...
        for (int i = 1; i <= 4; i++) {
            login("203.0.113." + i).andExpect(status().isUnauthorized());
        }

        // ...but the global bucket (4) is used up, whatever the header says.
        login("203.0.113.99").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }
}
