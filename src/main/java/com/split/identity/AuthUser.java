package com.split.identity;

import com.split.user.Role;

/** The signed-in caller of the current request, kept in the SecurityContext. Built from the database row. */
public record AuthUser(Long id, Role role) {
}
