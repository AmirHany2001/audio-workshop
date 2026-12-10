package com.split.identity;

import com.split.platform.ApiException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

/**
 * Registration steps that need no database transaction. It is not @Transactional on purpose: hashing a
 * password is slow, and a transaction would hold a pooled connection (the pool has only 5) while it waits.
 */
@Service
public class RegistrationService {

    private static final String EMAIL_UNIQUE_INDEX = "uq_users_email_lower";

    private final RegistrationSettings settings;
    private final PasswordEncoder passwordEncoder;
    private final AccountCreator accountCreator;

    RegistrationService(RegistrationSettings settings, PasswordEncoder passwordEncoder,
            AccountCreator accountCreator) {
        this.settings = settings;
        this.passwordEncoder = passwordEncoder;
        this.accountCreator = accountCreator;
    }

    public RegisterResponse register(RegisterRequest request, String language) {
        RegistrationMode mode = settings.current();
        if (mode == RegistrationMode.CLOSED) {
            throw new ApiException(AuthErrorCode.REGISTRATION_CLOSED);
        }
        String inviteCode = request.inviteCode();
        if (mode == RegistrationMode.INVITE_ONLY && (inviteCode == null || inviteCode.isBlank())) {
            throw new ApiException(AuthErrorCode.INVITE_INVALID);
        }

        String email = request.email().trim();
        // Hash BEFORE looking at the email, so a known email and a new email take the same time.
        String passwordHash = passwordEncoder.encode(request.password());

        try {
            accountCreator.create(email, passwordHash, language, mode, inviteCode);
            return RegisterResponse.verificationPending();
        } catch (DataIntegrityViolationException e) {
            // Two requests with the same email passed the early check together; the unique index stopped one.
            // The transaction is already rolled back here, so the invite use was given back too.
            // The other request owns the account and queued its mail, so this one answers like a normal success.
            if (e.getMessage() != null && e.getMessage().contains(EMAIL_UNIQUE_INDEX)) {
                return RegisterResponse.verificationPending();
            }
            throw e;
        }
    }
}
