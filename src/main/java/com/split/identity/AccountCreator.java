package com.split.identity;

import com.split.config.AppProperties;
import com.split.platform.ApiException;
import com.split.user.User;
import com.split.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The database part of registration, in ONE transaction: use the invite, create the user, store the consents and
 * queue the verification mail (outbox).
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
    private final AccountMailQueue mailQueue;
    private final BannedEmails banned;

    AccountCreator(UserRepository users, UserConsentRepository consents, InviteCodes invites,
            AppProperties properties, AccountMailQueue mailQueue, BannedEmails banned) {
        this.banned = banned;
        this.mailQueue = mailQueue;
        this.users = users;
        this.consents = consents;
        this.invites = invites;
        this.properties = properties;
    }

    @Transactional
    void create(String email, String passwordHash, String language, RegistrationMode mode, String inviteCode) {
        // A banned address cannot sign up, and its invite is not used up by the attempt.
        if (banned.isBanned(email)) {
            throw new ApiException(AuthErrorCode.ACCOUNT_BANNED);
        }
        // The invite comes first. Its answer must not depend on the email, otherwise a wrong invite plus a
        // known email would give a different error than a wrong invite plus a new email.
        Long inviteId = null;
        if (mode == RegistrationMode.INVITE_ONLY) {
            inviteId = invites.consume(inviteCode)
                    .orElseThrow(() -> new ApiException(AuthErrorCode.INVITE_INVALID));
        }

        // Friendly early check. The unique index is the real guarantee (see RegistrationService).
        // The answer to the caller is the same as for a new account; the owner is told by e-mail instead.
        User existing = users.findByEmailIgnoreCase(email).orElse(null);
        if (existing != null) {
            if (inviteId != null) {
                invites.giveBack(inviteId);   // an existing address does not use up an invite
            }
            mailQueue.enqueueUnlessRecent(existing.getId(), MailOutboxType.ACCOUNT_EXISTS_NOTICE);
            return;
        }

        User user = new User(email, passwordHash, null);
        user.setPreferredLanguage(language);
        user.setInviteCodeId(inviteId);
        users.saveAndFlush(user);   // flush now so a duplicate-email race fails here, inside the transaction

        consents.save(new UserConsent(user.getId(), ConsentDocument.TERMS, properties.legal().termsVersion()));
        consents.save(new UserConsent(user.getId(), ConsentDocument.PRIVACY, properties.legal().privacyVersion()));
        // Same transaction as the user: either both exist or neither does. A crash cannot leave a user without the mail.
        mailQueue.enqueue(user.getId(), MailOutboxType.VERIFY_EMAIL);
    }
}
