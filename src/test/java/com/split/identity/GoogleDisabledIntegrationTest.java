package com.split.identity;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Without GOOGLE_CLIENT_ID (production today) the app starts and the Google URLs do not exist. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class GoogleDisabledIntegrationTest {

    @Autowired
    MockMvc mvc;

    @Test
    void googleUrlsAreDeniedLikeAnyUnknownRoute() throws Exception {
        mvc.perform(get("/api/v1/auth/oauth2/authorization/google"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(get("/api/v1/auth/oauth2/callback").param("code", "x").param("state", "y"))
                .andExpect(status().isUnauthorized());
    }
}
