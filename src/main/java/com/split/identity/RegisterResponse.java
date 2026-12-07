package com.split.identity;

/** What the client learns about the new account. Never the password or its hash. */
public record RegisterResponse(Long id, String email) {
}
