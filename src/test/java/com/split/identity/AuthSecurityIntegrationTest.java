package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.split.support.PostgresTestConfig;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import com.nimbusds.jose.jwk.source.ImmutableSecret;

/** Login, the JWT filter and the default-deny rules, against the full application and a real PostgreSQL. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(PostgresTestConfig.class)
class AuthSecurityIntegrationTest {

    private static final String EMAIL = "alice@example.com";
    private static final String PASSWORD = "Correct-Horse-9-Battery";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PasswordEncoder passwordEncoder;

    @Autowired
    JwtEncoder realEncoder;

    @BeforeEach
    void cleanDatabase() {
        jdbc.sql("DELETE FROM user_consents").update();
        jdbc.sql("DELETE FROM users").update();
        createUser(EMAIL, PASSWORD);
    }

    private void createUser(String email, String password) {
        jdbc.sql("INSERT INTO users (email, password_hash, email_verified_at) VALUES (:e, :h, now())")
                .param("e", email).param("h", passwordEncoder.encode(password)).update();
    }

    private long userId() {
        return jdbc.sql("SELECT id FROM users WHERE lower(email) = :e").param("e", EMAIL).query(Long.class).single();
    }

    private ResultActions login(String email, String password) throws Exception {
        String body = "{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private String loginToken() throws Exception {
        String json = login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.replaceAll(".*\"accessToken\":\"([^\"]+)\".*", "$1");
    }

    private ResultActions me(String token) throws Exception {
        return mvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token));
    }

    /** A token signed with the real key but with claims chosen by the test. */
    private String forge(JwtEncoder encoder, String issuer, String audience, String subject, Instant issuedAt,
            Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).audience(List.of(audience)).subject(subject)
                .issuedAt(issuedAt).expiresAt(expiresAt).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    private String forgeValid(JwtEncoder encoder, String issuer, String audience) {
        Instant now = Instant.now();
        return forge(encoder, issuer, audience, String.valueOf(userId()), now, now.plusSeconds(600));
    }

    private static String strip(String body) {
        return body.replaceAll("\"requestId\":\"[^\"]*\",?", "");
    }

    // ---- login ----

    @Test
    void loginReturnsATokenThatOpensMe() throws Exception {
        login(EMAIL, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        me(loginToken())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(content().string(not(containsString("hash"))))
                .andExpect(content().string(not(containsString("password"))));
    }

    @Test
    void emailIsMatchedIgnoringCase() throws Exception {
        login("ALICE@Example.COM", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongPasswordUnknownEmailAndGoogleOnlyAccountGiveTheSameAnswer() throws Exception {
        jdbc.sql("INSERT INTO users (email, google_sub, email_verified_at) VALUES ('g@example.com', 'sub-1', now())").update();

        String wrongPassword = login(EMAIL, "not the password").andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")).andReturn().getResponse()
                .getContentAsString();
        String unknownEmail = login("nobody@example.com", PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String googleOnly = login("g@example.com", PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(strip(unknownEmail)).isEqualTo(strip(wrongPassword));
        assertThat(strip(googleOnly)).isEqualTo(strip(wrongPassword));
    }

    @Test
    void passwordLongerThanBcryptLimitIsJustInvalidCredentials() throws Exception {
        login(EMAIL, "ا".repeat(60)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void suspendedAccountWithCorrectPasswordIsForbidden() throws Exception {
        jdbc.sql("UPDATE users SET status = 'SUSPENDED'").update();

        login(EMAIL, PASSWORD).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
        // ...but a wrong password still gives the generic answer, not "suspended".
        login(EMAIL, "wrong").andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void emptyLoginFieldsAreValidationErrors() throws Exception {
        login("", "").andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    // ---- the filter and the 401 / 403 answers ----

    @Test
    void meWithoutTokenIs401InTheStandardShapeInBothLanguages() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("You need to sign in to do this."))
                .andExpect(jsonPath("$.requestId").isNotEmpty());

        mvc.perform(get("/api/v1/me").header("Accept-Language", "ar")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("يجب تسجيل الدخول للقيام بهذا."));
    }

    @Test
    void garbageTokenIs401() throws Exception {
        me("not-a-jwt").andExpect(status().isUnauthorized());
    }

    @Test
    void tamperedTokenIs401() throws Exception {
        String token = loginToken();
        String[] parts = token.split("\\.");
        // Change a character in the middle of the signature.
        char[] signature = parts[2].toCharArray();
        signature[10] = signature[10] == 'A' ? 'B' : 'A';
        String tampered = parts[0] + "." + parts[1] + "." + new String(signature);

        me(token).andExpect(status().isOk());
        me(tampered).andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePayloadWithoutResigningIs401() throws Exception {
        String token = loginToken();
        String[] parts = token.split("\\.");
        String evilPayload = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(("{\"sub\":\"1\",\"iss\":\"audio-workshop\",\"aud\":\"audio-workshop-api\","
                        + "\"exp\":9999999999}").getBytes(StandardCharsets.UTF_8));

        me(parts[0] + "." + evilPayload + "." + parts[2]).andExpect(status().isUnauthorized());
    }

    @Test
    void unsignedTokenWithAlgNoneIs401() throws Exception {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        String header = base64.encodeToString("{\"alg\":\"none\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
        String payload = base64.encodeToString(("{\"sub\":\"%d\",\"iss\":\"audio-workshop\","
                + "\"aud\":\"audio-workshop-api\",\"exp\":9999999999}").formatted(userId())
                .getBytes(StandardCharsets.UTF_8));

        me(header + "." + payload + ".").andExpect(status().isUnauthorized());
    }

    @Test
    void expiredTokenIs401() throws Exception {
        Instant now = Instant.now();
        String expired = forge(realEncoder, "audio-workshop", "audio-workshop-api", String.valueOf(userId()),
                now.minusSeconds(7200), now.minusSeconds(3600));

        me(expired).andExpect(status().isUnauthorized());
        // The same claims with a future expiry are accepted, so the expiry is the only difference.
        me(forgeValid(realEncoder, "audio-workshop", "audio-workshop-api")).andExpect(status().isOk());
    }

    @Test
    void tokenSignedWithAnotherKeyIs401() throws Exception {
        var otherKey = new SecretKeySpec("a-completely-different-secret-of-32-chars!!".getBytes(StandardCharsets.UTF_8),
                "HmacSHA256");
        JwtEncoder otherEncoder = new NimbusJwtEncoder(new ImmutableSecret<>(otherKey));

        me(forgeValid(otherEncoder, "audio-workshop", "audio-workshop-api")).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongIssuerOrAudienceIs401() throws Exception {
        me(forgeValid(realEncoder, "someone-else", "audio-workshop-api")).andExpect(status().isUnauthorized());
        me(forgeValid(realEncoder, "audio-workshop", "another-api")).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenOfASuspendedUserStopsWorkingAtOnce() throws Exception {
        String token = loginToken();
        me(token).andExpect(status().isOk());

        jdbc.sql("UPDATE users SET status = 'SUSPENDED'").update();

        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenOfADeletedUserIs401() throws Exception {
        String token = loginToken();

        jdbc.sql("DELETE FROM users").update();

        me(token).andExpect(status().isUnauthorized());
    }

    @Test
    void roleChangeAppliesAtOnceBecauseItIsReadFromTheDatabase() throws Exception {
        String token = loginToken();
        me(token).andExpect(jsonPath("$.role").value("USER"));

        jdbc.sql("UPDATE users SET role = 'ADMIN'").update();

        me(token).andExpect(jsonPath("$.role").value("ADMIN"));
    }

    // ---- default deny and public endpoints ----

    @Test
    void routeThatIsNotListedIsDeniedByDefault() throws Exception {
        // Signed in but the route is not in the rules: 403. Anonymous: 401.
        mvc.perform(get("/api/v1/not-listed").header("Authorization", "Bearer " + loginToken()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("FORBIDDEN"));
        mvc.perform(get("/api/v1/not-listed")).andExpect(status().isUnauthorized());
    }

    @Test
    void sensitiveActuatorEndpointsAreDeniedEvenWhenSignedIn() throws Exception {
        mvc.perform(get("/actuator/env").header("Authorization", "Bearer " + loginToken()))
                .andExpect(status().isForbidden());
    }

    @Test
    void publicEndpointsWorkWithoutATokenAndIgnoreAStaleOne() throws Exception {
        mvc.perform(get("/api/v1/ping")).andExpect(status().isOk());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/ping").header("Authorization", "Bearer stale-or-garbage")).andExpect(status().isOk());
        // A stale token must not block login either.
        mvc.perform(post("/api/v1/auth/login").header("Authorization", "Bearer stale-or-garbage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, PASSWORD)))
                .andExpect(status().isOk());
    }
}
