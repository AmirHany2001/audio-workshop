package com.split.identity;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

/** Every field is optional: no body means one use, no expiry, no note ("for Ahmed"). */
public record CreateInviteCodeRequest(
        @Min(value = 1, message = "validation.min")
        @Max(value = 100, message = "validation.max")
        Integer maxUses,

        @Min(value = 1, message = "validation.min")
        @Max(value = 365, message = "validation.max")
        Integer expiresInDays,

        @jakarta.validation.constraints.Size(max = 100, message = "validation.max")
        String note) {
}
