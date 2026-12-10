package com.split.identity;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Both fields are optional: no body means one use and no expiry. */
public record CreateInviteCodeRequest(
        @Min(value = 1, message = "validation.min")
        @Max(value = 100, message = "validation.max")
        Integer maxUses,

        @Min(value = 1, message = "validation.min")
        @Max(value = 365, message = "validation.max")
        Integer expiresInDays) {
}
