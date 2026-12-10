package com.split.platform;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

/** The per-IP limiter on login and register. A small limit (3) makes it easy to hit; it gets its own context. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
@TestPropertySource(properties = {"app.rate-limit.auth-per-minute=3", "app.rate-limit.global-auth-per-minute=1000"})
class RateLimitIntegrationTest {

    @Autowired
    MockMvc mvc;

    private ResultActions login(String address, String forwardedFor) throws Exception {
        var request = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                // A new email each time, so the per-email lockout (also a 429) never interferes with this test.
                .content("{\"email\":\"rl-%d@example.com\",\"password\":\"x\"}".formatted(System.nanoTime()))
                .with(r -> {
                    r.setRemoteAddr(address);
                    return r;
                });
        if (forwardedFor != null) {
            request.header("X-Forwarded-For", forwardedFor);
        }
        return mvc.perform(request);
    }

    @Test
    void thefourthLoginFromOneAddressInAMinuteIs429WithRetryAfter() throws Exception {
        String address = "10.1.0.1";
        for (int i = 0; i < 3; i++) {
            login(address, null).andExpect(status().isUnauthorized());   // allowed, wrong credentials
        }

        MvcResult limited = login(address, null).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"))
                .andExpect(jsonPath("$.requestId").isNotEmpty()).andReturn();

        assertThat(Long.parseLong(limited.getResponse().getHeader("Retry-After"))).isBetween(1L, 60L);
    }

    @Test
    void anotherAddressHasItsOwnBucket() throws Exception {
        for (int i = 0; i < 4; i++) {
            login("10.1.0.2", null);
        }

        login("10.1.0.3", null).andExpect(status().isUnauthorized());
    }

    @Test
    void registerHasItsOwnBucketAndOtherEndpointsAreNotLimited() throws Exception {
        String address = "10.1.0.5";
        for (int i = 0; i < 4; i++) {
            login(address, null);
        }

        // Login is exhausted for this address, register is not (an empty body is a 400, not a 429).
        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}")
                        .with(r -> {
                            r.setRemoteAddr(address);
                            return r;
                        }))
                .andExpect(status().isBadRequest());
        for (int i = 0; i < 6; i++) {
            mvc.perform(get("/api/v1/ping").with(r -> {
                r.setRemoteAddr(address);
                return r;
            })).andExpect(status().isOk());
        }
    }

    @Test
    void limitMessageIsTranslated() throws Exception {
        String address = "10.1.0.6";
        for (int i = 0; i < 3; i++) {
            login(address, null);
        }

        mvc.perform(post("/api/v1/auth/login").header("Accept-Language", "ar")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"email\":\"a@b.co\",\"password\":\"x\"}")
                        .with(r -> {
                            r.setRemoteAddr(address);
                            return r;
                        }))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value("طلبات كثيرة جدًا. من فضلك أبطئ وحاول بعد قليل."));
    }
}
