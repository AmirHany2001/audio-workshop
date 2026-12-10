package com.split.identity;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import com.split.user.UserRepository;

/**
 * Not @Transactional on purpose (like RegistrationService): BCrypt is slow and must not hold a pooled connection.
 */
@Service
class PasswordResetService {

    private final UserRepository users;
    private final AccountMailQueue queue;
    private final PasswordEncoder passwordEncoder;
    private final PasswordResetApplier applier;

    PasswordResetService(UserRepository users, AccountMailQueue queue, PasswordEncoder passwordEncoder,
            PasswordResetApplier applier) {
        this.users = users;
        this.queue = queue;
        this.passwordEncoder = passwordEncoder;
        this.applier = applier;
    }

    /**
     * Always looks the same to the caller (202). An existing account gets a queued mail (at most one per cooldown,
     * so this cannot flood an inbox); an unknown address gets nothing. The slow part, sending, happens later in the
     * outbox dispatcher, so the response time does not show which case it was.
     */
    void request(String email) {
        users.findByEmailIgnoreCase(email.trim())
                .ifPresent(user -> queue.enqueueUnlessRecent(user.getId(), MailOutboxType.RESET_PASSWORD));
    }

    /** The hash is made first, outside any transaction; a wrong token then costs the same as a right one. */
    void confirm(String token, String newPassword) {
        String hash = passwordEncoder.encode(newPassword);
        applier.apply(token.trim(), hash);
    }
}
