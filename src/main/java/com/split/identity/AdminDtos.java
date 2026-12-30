package com.split.identity;

import com.split.user.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.List;

/** Request and response shapes of the admin tools. Nothing here carries a password, a hash or a token. */
final class AdminDtos {

    private AdminDtos() {
    }

    /** One row of the account list. {@code status} is what counts now: a suspension that ran out reads ACTIVE. */
    record AdminUser(long id, String email, Role role, String status, Instant suspendedUntil, boolean hasPassword,
            boolean hasGoogle, boolean emailVerified, Instant createdAt, Instant lastActiveAt, int clipCount,
            long usedBytes, Integer maxClipsOverride, Integer maxStorageMbOverride, Integer dailySplitsOverride,
            Integer dailyCharsOverride,
            Integer dailyMelodiesOverride) {
    }

    /** What an account without its own numbers gets. */
    record LimitDefaults(long maxClips, long maxStorageMb, int dailySplits, int dailyChars,
            int dailyMelodies) {
    }

    /**
     * An account's own limits; a missing number means the default. 30 MB is the largest single result, so a smaller
     * storage limit would refuse every upload.
     */
    record LimitsRequest(
            @Min(value = 1, message = "validation.min") @Max(value = 1000, message = "validation.max") Integer maxClips,
            @Min(value = 30, message = "validation.min") @Max(value = 5120, message = "validation.max")
            Integer maxStorageMb,
            @Min(value = 0, message = "validation.min") @Max(value = 100, message = "validation.max")
            Integer dailySplits,
            @Min(value = 0, message = "validation.min") @Max(value = 100000, message = "validation.max")
            Integer dailyChars,
            @Min(value = 0, message = "validation.min") @Max(value = 100, message = "validation.max")
            Integer dailyMelodies) {
    }

    record AdminUserPage(List<AdminUser> items, int page, int size, long total, LimitDefaults defaults) {
    }

    record SuspendRequest(
            @NotNull(message = "validation.required") @Min(value = 1, message = "validation.min")
            @Max(value = 365, message = "validation.max") Integer days,
            @Size(max = 500, message = "validation.max") String reason) {
    }

    record ReasonRequest(@Size(max = 500, message = "validation.max") String reason) {
    }

    record BanRequest(
            @NotBlank(message = "validation.required") @Email(message = "validation.email")
            @Size(max = 254, message = "validation.max") String email,
            @Size(max = 500, message = "validation.max") String reason) {
    }

    /** Deleting needs the account's e-mail typed again, so a wrong row cannot be removed by a stray click. */
    record AdminDeleteRequest(
            @NotBlank(message = "validation.required") @Size(max = 254, message = "validation.max") String confirmEmail,
            @Size(max = 500, message = "validation.max") String reason) {
    }

    record BanEntry(long id, String email, String reason, Instant createdAt) {
    }

    record AuditEntry(long id, String action, Long targetUserId, String targetEmail, String reason, Instant createdAt,
            String adminEmail) {
    }

    record AuditPage(List<AuditEntry> items, int page, int size, long total) {
    }

    record InviteEntry(long id, String note, int maxUses, int usedCount, Instant expiresAt, Instant revokedAt,
            Instant createdAt, String state, List<String> usedBy) {
    }
}
