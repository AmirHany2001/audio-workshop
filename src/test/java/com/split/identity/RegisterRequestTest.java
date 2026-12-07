package com.split.identity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RegisterRequestTest {

    @Test
    void toStringHidesPasswordInviteCodeAndEmail() {
        var request = new RegisterRequest("alice@example.com", "my secret password", "INVITE-123", true);

        assertThat(request.toString())
                .doesNotContain("alice", "my secret password", "INVITE-123")
                .contains("acceptTerms=true");
    }
}
