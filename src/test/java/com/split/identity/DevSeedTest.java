package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresContainerConfig;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

/** The dev profile (default) loads db/dev: the seeded admin can sign in and the seeded invite code registers. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresContainerConfig.class)   // no "without dev seed" override here
class DevSeedTest {

    @Autowired
    MockMvc mvc;
    @Autowired
    JdbcClient jdbc;

    @Test
    void seededAdminSignsInAndSeededInviteCodeWorks() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"admin@example.test\",\"password\":\"dev-admin-password\"}"))
                .andExpect(status().isOk());

        mvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"dev-friend@example.test\",\"password\":\"Correct-Horse-9-Battery\","
                                + "\"inviteCode\":\"DEVX-0000-0000\",\"acceptTerms\":true}"))
                .andExpect(status().isAccepted());
        assertThat(jdbc.sql("SELECT role FROM users WHERE email = 'admin@example.test'")
                .query(String.class).single()).isEqualTo("ADMIN");
    }

    @Test
    void productionProfileDoesNotListTheSeedFolder() throws Exception {
        String prod = new String(getClass().getResourceAsStream("/application-prod.yml").readAllBytes());
        assertThat(prod).doesNotContain("db/dev");
        String main = new String(getClass().getResourceAsStream("/application.yml").readAllBytes());
        assertThat(main).doesNotContain("db/dev");
    }
}
