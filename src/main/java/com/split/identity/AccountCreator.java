package com.split.identity;

import com.split.config.AppProperties;
import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database part of registration, in ONE transaction: use the invite, create the user, store the consents.
 * If anything throws a RuntimeException, all of it is rolled back (the invite use is given back).
 * It is a separate bean from RegistrationService on purpose: a call between two methods of the same class
 * would skip the transaction proxy and the annotation would do nothing.
 */
@Service
class AccountCreator {

    private final UserRepository users;
    private final UserConsentRepository consents;
    private final InviteCodes invites;
    private final AppProperties properties;

    AccountCreator(UserRepository users, UserConsentRepository consents, InviteCodes invites,
            AppProperties properties) {
        this.users = users;
        this.consents = consents;
        this.invites = invites;
        this.properties = properties;
    }

    @Transactional
    User create(String email, String passwordHash, String language, RegistrationMode mode, String inviteCode) {
        // The invite comes first. Its answer must not depend on the email, otherwise a wrong invite plus a
        // known email would give a different error than a wrong invite plus a new email.
        Long inviteId = null;
        if (mode == RegistrationMode.INVITE_ONLY) {
            inviteId = invites.consume(inviteCode)
                    .orElseThrow(() -> new ApiException(AuthErrorCode.INVITE_INVALID));
        }

        // Friendly early check. The unique index is the real guarantee (see RegistrationService).
        // Throwing here rolls back the invite use above.
        if (users.findByEmailIgnoreCase(email).isPresent()) {
            throw new ApiException(AuthErrorCode.REGISTRATION_REJECTED);
        }

        User user = new User(email, passwordHash, null);
        user.setPreferredLanguage(language);
        user.setInviteCodeId(inviteId);
        users.saveAndFlush(user);   // flush now so a duplicate-email race fails here, inside the transaction

        consents.save(new UserConsent(user.getId(), ConsentDocument.TERMS, properties.legal().termsVersion()));
        consents.save(new UserConsent(user.getId(), ConsentDocument.PRIVACY, properties.legal().privacyVersion()));
        return user;
    }
}
