package com.split.identity;

import com.split.user.Role;

/** The signed-in user's own profile. Never includes the password hash; hasPassword is false for a Google-only account. */
public record MeResponse(Long id, String email, Role role, String preferredLanguage, boolean emailVerified,
        boolean hasPassword) {
}
