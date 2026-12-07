package com.split.identity;

import com.split.user.Role;

/** The signed-in user's own profile. Never includes the password hash. */
public record MeResponse(Long id, String email, Role role, String preferredLanguage, boolean emailVerified) {
}
