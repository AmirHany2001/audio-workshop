package com.split.identity;

import com.split.platform.ApiException;
import com.split.platform.CommonErrorCode;
import com.split.user.User;
import com.split.user.UserRepository;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/me")
class MeController {

    private final UserRepository users;

    MeController(UserRepository users) {
        this.users = users;
    }

    /** The principal was put in the SecurityContext by JwtAuthenticationFilter for this request only. */
    @GetMapping
    MeResponse me(@AuthenticationPrincipal AuthUser principal) {
        User user = users.findById(principal.id())
                .orElseThrow(() -> new ApiException(CommonErrorCode.UNAUTHENTICATED));
        return new MeResponse(user.getId(), user.getEmail(), user.getRole(), user.getPreferredLanguage(),
                user.getEmailVerifiedAt() != null);
    }
}
