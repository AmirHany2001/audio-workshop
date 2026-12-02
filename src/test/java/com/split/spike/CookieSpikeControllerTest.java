package com.split.spike;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(CookieSpikeController.class)
class CookieSpikeControllerTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    void setsHttpOnlySecureLaxCookie() throws Exception {
        mockMvc.perform(post("/api/v1/spike/cookie"))
                .andExpect(status().isOk())
                .andExpect(header().string("Set-Cookie", containsString("HttpOnly")))
                .andExpect(header().string("Set-Cookie", containsString("Secure")))
                .andExpect(header().string("Set-Cookie", containsString("SameSite=Lax")));
    }

    @Test
    void reportsCookieWhenSent() throws Exception {
        mockMvc.perform(get("/api/v1/spike/cookie").cookie(new Cookie("aw_refresh_spike", "abc")))
                .andExpect(jsonPath("$.cookieReceived").value("YES (abc)"));
    }

    @Test
    void reportsNoCookieWhenMissing() throws Exception {
        mockMvc.perform(get("/api/v1/spike/cookie"))
                .andExpect(jsonPath("$.cookieReceived").value("NO"));
    }
}
