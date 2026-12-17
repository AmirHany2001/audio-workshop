package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import com.split.user.User;
import com.split.user.UserRepository;
import org.springframework.stereotype.Service;

/** The signed-in user's own profile. The controller calls this; it does not touch the repository or the entity. */
@Service
class MeService {

    private final UserRepository users;

    MeService(UserRepository users) {
        this.users = users;
    }

    MeResponse update(long userId, String preferredLanguage) {
        users.updatePreferredLanguage(userId, preferredLanguage);
        return get(userId);
    }

    MeResponse get(long userId) {
        User user = users.findById(userId).orElseThrow(() -> new ApiException(CommonErrorCode.UNAUTHENTICATED));
        return new MeResponse(user.getId(), user.getEmail(), user.getRole(), user.getPreferredLanguage(),
                user.getEmailVerifiedAt() != null);
    }
}
