package com.split.identity;

/**
 * The answer to POST /auth/register: the same for a new address and an address that already has an account, so the
 * response cannot be used to find out who is registered. What really happened is told to the owner by e-mail.
 */
public record RegisterResponse(String status) {

    public static RegisterResponse verificationPending() {
        return new RegisterResponse("VERIFICATION_PENDING");
    }
}
