package com.split.identity;

import com.split.config.AppProperties;
import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import java.time.Clock;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates the account of a first Google sign-in in ONE transaction: use the invite, replace an unverified account that
 * holds the same e-mail, create the user, store the consents. Any exception rolls everything back (the invite use too).
 * A separate bean from GoogleSignupService so the @Transactional proxy applies.
 */
@Service
class GoogleAccountCreator {

    private final UserRepository users;
    private final UserConsentRepository consents;
    private final InviteCodes invites;
    private final AppProperties properties;
    private final Clock clock;
    private final BannedEmails banned;

    GoogleAccountCreator(UserRepository users, UserConsentRepository consents, InviteCodes invites,
            AppProperties properties, Clock clock, BannedEmails banned) {
        this.banned = banned;
        this.users = users;
        this.consents = consents;
        this.invites = invites;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    User create(GoogleSignup signup, String language, RegistrationMode mode, String inviteCode) {
        if (banned.isBanned(signup.email())) {
            throw new ApiException(AuthErrorCode.ACCOUNT_BANNED);   // before the invite is used
        }
        Long inviteId = null;
        if (mode == RegistrationMode.INVITE_ONLY) {
            inviteId = invites.consume(inviteCode)
                    .orElseThrow(() -> new ApiException(AuthErrorCode.INVITE_INVALID));
        }

        // Somebody else (or a double click) already finished this sign-up: the next Google login simply signs in.
        if (users.findByGoogleSub(signup.googleSub()).isPresent()) {
            throw new ApiException(AuthErrorCode.GOOGLE_SIGNUP_INVALID);
        }

        User sameEmail = users.findByEmailIgnoreCase(signup.email()).orElse(null);
        if (sameEmail != null) {
            if (sameEmail.getEmailVerifiedAt() != null) {
                // A verified account with this address exists. Linking is done at the Google login (both sides
                // verified); here it would mean the account appeared after that login, so start again.
                throw new ApiException(AuthErrorCode.GOOGLE_SIGNUP_INVALID);
            }
            // Pre-hijack defence: the old account never proved it owns the address, Google just did. Its password
            // is removed together with the row (tokens, outbox rows and consents go with it, ON DELETE CASCADE).
            users.deleteById(sameEmail.getId());
            users.flush();
        }

        User user = new User(signup.email(), null, signup.googleSub());
        user.setEmailVerifiedAt(clock.instant());
        user.setPreferredLanguage(language);
        user.setInviteCodeId(inviteId);
        users.saveAndFlush(user);

        consents.save(new UserConsent(user.getId(), ConsentDocument.TERMS, properties.legal().termsVersion()));
        consents.save(new UserConsent(user.getId(), ConsentDocument.PRIVACY, properties.legal().privacyVersion()));
        return user;
    }
}
