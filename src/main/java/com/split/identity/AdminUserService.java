package com.split.identity;

import com.split.identity.AdminDtos.LimitDefaults;
import com.split.identity.AdminDtos.AdminUser;
import com.split.identity.AdminDtos.AdminUserPage;
import com.split.identity.AdminDtos.AuditEntry;
import com.split.identity.AdminDtos.AuditPage;
import com.split.identity.AdminDtos.BanEntry;
import com.split.platform.ApiException;
import com.split.user.AccountUsage;
import com.split.user.AccountUsageReader;
import com.split.user.Role;
import com.split.user.User;
import com.split.user.UserRepository;
import com.split.user.UserStatus;
import java.sql.Types;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * What the single administrator can do to other people's accounts. Every action: loads the target, refuses an
 * administrator or oneself, does the change and the refresh-token revocation, and writes the audit line, all in one
 * transaction (the delete is the exception: it follows the same order as the user's own deletion). The admin never
 * sees a password, a hash, a token, or the title or audio of a clip.
 */
@Service
class AdminUserService {

    private static final int MAX_PAGE_SIZE = 50;
    private static final long MEGABYTE = 1024 * 1024;

    private final JdbcClient jdbc;
    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final BannedEmails banned;
    private final AdminAudit audit;
    private final AccountMailQueue mailQueue;
    private final AccountUsageReader usageReader;
    private final AccountDeletionService deletion;
    private final Clock clock;
    private final int defaultDailySplits;
    private final int defaultDailyChars;
    private final int defaultDailyMelodies;

    AdminUserService(JdbcClient jdbc, UserRepository users, RefreshTokenRepository refreshTokens,
            BannedEmails banned, AdminAudit audit, AccountMailQueue mailQueue, AccountUsageReader usageReader,
            AccountDeletionService deletion, Clock clock,
            @Value("${app.separation.daily-limit:5}") int defaultDailySplits,
            @Value("${app.voiceover.daily-chars:10000}") int defaultDailyChars,
            @Value("${app.melody.daily-limit:5}") int defaultDailyMelodies) {
        this.jdbc = jdbc;
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.banned = banned;
        this.audit = audit;
        this.mailQueue = mailQueue;
        this.usageReader = usageReader;
        this.deletion = deletion;
        this.clock = clock;
        this.defaultDailySplits = defaultDailySplits;
        this.defaultDailyChars = defaultDailyChars;
        this.defaultDailyMelodies = defaultDailyMelodies;
    }

    // ---- reading ---------------------------------------------------------------------------------------------

    @Transactional(readOnly = true)
    AdminUserPage list(String query, int page, int size) {
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int pageNo = Math.max(0, page);
        String pattern = "%" + escapeLike(query == null ? "" : query.trim().toLowerCase(java.util.Locale.ROOT)) + "%";
        long total = jdbc.sql("""
                        SELECT count(*) FROM users
                         WHERE status <> 'DELETING' AND lower(email) LIKE :p ESCAPE '\\'
                        """).param("p", pattern).query(Long.class).single();
        Instant now = clock.instant();
        List<AdminUser> rows = jdbc.sql("""
                        SELECT u.id, u.email, u.role, u.status, u.suspended_until,
                               (u.password_hash IS NOT NULL) AS has_password, (u.google_sub IS NOT NULL) AS has_google,
                               (u.email_verified_at IS NOT NULL) AS verified, u.created_at,
                               u.max_clips_override, u.max_bytes_override, u.daily_splits_override, u.daily_chars_override, u.daily_melodies_override,
                               (SELECT max(r.created_at) FROM refresh_tokens r WHERE r.user_id = u.id) AS last_active
                          FROM users u
                         WHERE u.status <> 'DELETING' AND lower(u.email) LIKE :p ESCAPE '\\'
                         ORDER BY u.created_at DESC, u.id DESC
                         LIMIT :size OFFSET :offset
                        """)
                .param("p", pattern).param("size", pageSize).param("offset", (long) pageNo * pageSize)
                .query((rs, n) -> {
                    Instant until = ts(rs.getTimestamp("suspended_until"));
                    String status = rs.getString("status");
                    if ("SUSPENDED".equals(status) && until != null && !until.isAfter(now)) {
                        status = "ACTIVE";   // it has run out; the next sign-in (or housekeeping) writes it down
                        until = null;
                    }
                    return new AdminUser(rs.getLong("id"), rs.getString("email"), Role.valueOf(rs.getString("role")),
                            status, until, rs.getBoolean("has_password"), rs.getBoolean("has_google"),
                            rs.getBoolean("verified"), ts(rs.getTimestamp("created_at")),
                            ts(rs.getTimestamp("last_active")), 0, 0, (Integer) rs.getObject("max_clips_override"),
                            megabytes((Long) rs.getObject("max_bytes_override")),
                            (Integer) rs.getObject("daily_splits_override"),
                            (Integer) rs.getObject("daily_chars_override"),
                            (Integer) rs.getObject("daily_melodies_override"));
                }).list();
        Map<Long, AccountUsage> usage = usageReader.usageOf(rows.stream().map(AdminUser::id).toList());
        List<AdminUser> items = rows.stream().map(u -> {
            AccountUsage mine = usage.getOrDefault(u.id(), AccountUsage.NONE);
            return new AdminUser(u.id(), u.email(), u.role(), u.status(), u.suspendedUntil(), u.hasPassword(),
                    u.hasGoogle(), u.emailVerified(), u.createdAt(), u.lastActiveAt(), mine.clips(), mine.bytes(),
                    u.maxClipsOverride(), u.maxStorageMbOverride(), u.dailySplitsOverride(),
                    u.dailyCharsOverride(),
                    u.dailyMelodiesOverride());
        }).toList();
        return new AdminUserPage(items, pageNo, pageSize, total, limitDefaults());
    }

    private LimitDefaults limitDefaults() {
        return new LimitDefaults(setting("max_clips_per_user"), setting("max_bytes_per_user") / MEGABYTE,
                defaultDailySplits, defaultDailyChars,
                defaultDailyMelodies);
    }

    private long setting(String key) {
        return jdbc.sql("SELECT value::bigint FROM app_settings WHERE key = :k").param("k", key)
                .query(Long.class).single();
    }

    private static Integer megabytes(Long bytes) {
        return bytes == null ? null : Math.toIntExact(bytes / MEGABYTE);
    }

    @Transactional(readOnly = true)
    List<BanEntry> bans() {
        return banned.list().stream().map(b -> new BanEntry(b.id(), b.email(), b.reason(), b.createdAt())).toList();
    }

    @Transactional(readOnly = true)
    AuditPage audit(int page, int size) {
        int pageSize = Math.max(1, Math.min(size, MAX_PAGE_SIZE));
        int pageNo = Math.max(0, page);
        List<AuditEntry> items = audit.page(pageNo, pageSize).stream().map(l -> new AuditEntry(l.id(), l.action(),
                l.targetUserId(), l.targetEmail(), l.reason(), l.createdAt(), l.adminEmail())).toList();
        return new AuditPage(items, pageNo, pageSize, audit.count());
    }

    // ---- changing --------------------------------------------------------------------------------------------

    /** Sends the person a "choose a new password" link. The admin never picks or sees a password. */
    @Transactional
    void sendPasswordReset(long adminId, long userId) {
        User target = target(adminId, userId);
        if (!mailQueue.enqueueUnlessRecent(target.getId(), MailOutboxType.RESET_PASSWORD)) {
            throw new ApiException(AuthErrorCode.MAIL_RECENTLY_SENT);
        }
        audit.record(adminId, "PASSWORD_RESET_MAIL", target.getId(), target.getEmail(), null);
    }

    @Transactional
    void sendVerification(long adminId, long userId) {
        User target = target(adminId, userId);
        if (target.getEmailVerifiedAt() != null) {
            throw new ApiException(AuthErrorCode.ALREADY_VERIFIED);
        }
        if (!mailQueue.enqueueUnlessRecent(target.getId(), MailOutboxType.VERIFY_EMAIL)) {
            throw new ApiException(AuthErrorCode.MAIL_RECENTLY_SENT);
        }
        audit.record(adminId, "VERIFY_MAIL", target.getId(), target.getEmail(), null);
    }

    /**
     * Gives an account its own limits, or (with nulls) the default ones again. Unlike the other actions this one is
     * allowed on an administrator, so the owner can raise their own numbers. Nothing already saved is removed.
     */
    @Transactional
    void setLimits(long adminId, long userId, Integer maxClips, Integer maxStorageMb, Integer dailySplits,
            Integer dailyChars, Integer dailyMelodies) {
        User target = users.findById(userId).filter(u -> u.getStatus() != UserStatus.DELETING)
                .orElseThrow(() -> new ApiException(AuthErrorCode.USER_NOT_FOUND));
        jdbc.sql("""
                        UPDATE users SET max_clips_override = :clips, max_bytes_override = :bytes,
                                         daily_splits_override = :splits,
                                         daily_chars_override = :chars,
                                         daily_melodies_override = :melodies
                         WHERE id = :id
                        """)
                .param("clips", maxClips, Types.INTEGER)
                .param("bytes", maxStorageMb == null ? null : maxStorageMb * MEGABYTE, Types.BIGINT)
                .param("splits", dailySplits, Types.INTEGER).param("chars", dailyChars, Types.INTEGER).param("melodies", dailyMelodies, Types.INTEGER).param("id", userId).update();
        audit.record(adminId, "LIMITS", target.getId(), target.getEmail(),
                "clips=" + orDefault(maxClips) + ", MB=" + orDefault(maxStorageMb) + ", splits=" + orDefault(dailySplits)
                        + ", chars=" + orDefault(dailyChars) + ", melodies=" + orDefault(dailyMelodies));
    }

    private static String orDefault(Integer number) {
        return number == null ? "default" : number.toString();
    }

    @Transactional
    void suspend(long adminId, long userId, int days, String reason) {
        User target = target(adminId, userId);
        if (target.getStatus() == UserStatus.BANNED) {
            throw new ApiException(AuthErrorCode.ADMIN_TARGET_FORBIDDEN);   // lift the ban first
        }
        Instant until = clock.instant().plus(Duration.ofDays(days));
        users.suspend(target.getId(), until);
        refreshTokens.revokeAllForUser(target.getId(), clock.instant());   // signed out on every device at once
        audit.record(adminId, "SUSPEND", target.getId(), target.getEmail(), withDays(reason, days));
    }

    @Transactional
    void unsuspend(long adminId, long userId) {
        User target = target(adminId, userId);
        if (target.getStatus() == UserStatus.SUSPENDED) {
            users.restoreAccess(target.getId());
            audit.record(adminId, "UNSUSPEND", target.getId(), target.getEmail(), null);
        }
    }

    /**
     * Bans an e-mail address. If an account has it, the account is closed and signed out everywhere; with no account
     * the address is simply blocked from signing up. An administrator's address cannot be banned.
     */
    @Transactional
    void ban(long adminId, String email, String reason) {
        User existing = users.findByEmailIgnoreCase(email.trim()).orElse(null);
        if (existing != null) {
            if (existing.getRole() == Role.ADMIN) {
                throw new ApiException(AuthErrorCode.ADMIN_TARGET_FORBIDDEN);
            }
            if (existing.getStatus() != UserStatus.DELETING) {
                users.ban(existing.getId());
                refreshTokens.revokeAllForUser(existing.getId(), clock.instant());
            }
        }
        banned.add(email, reason, adminId);
        audit.record(adminId, "BAN", existing == null ? null : existing.getId(), email.trim(), reason);
    }

    /** Removes the ban. An account that was closed by it is opened again; a deleted one stays gone. */
    @Transactional
    void unban(long adminId, long banId) {
        BannedEmails.Entry entry = banned.find(banId)
                .orElseThrow(() -> new ApiException(AuthErrorCode.ADMIN_ITEM_NOT_FOUND));
        banned.remove(banId);
        User existing = users.findByEmailIgnoreCase(entry.email()).orElse(null);
        if (existing != null && existing.getStatus() == UserStatus.BANNED) {
            users.restoreAccess(existing.getId());
        }
        audit.record(adminId, "UNBAN", existing == null ? null : existing.getId(), entry.email(), null);
    }

    /**
     * Deletes an account with everything it owns, like the user's own deletion but without a password. Not
     * transactional: the storage step must run with no connection held. The audit line is written first, after the
     * checks, so a crash in the middle still leaves a trace (and the recovery job finishes the deletion).
     */
    void delete(long adminId, long userId, String confirmEmail, String reason) {
        User target = target(adminId, userId);
        if (!target.getEmail().equalsIgnoreCase(confirmEmail.strip())) {
            throw new ApiException(AuthErrorCode.DELETE_CONFIRMATION_INVALID);
        }
        audit.record(adminId, "DELETE", target.getId(), target.getEmail(), reason);
        deletion.deleteByAdmin(target.getId());
    }

    // ---- helpers ---------------------------------------------------------------------------------------------

    /** The account to act on. An administrator (this one included) is never a target of these tools. */
    private User target(long adminId, long userId) {
        User target = users.findById(userId).orElseThrow(() -> new ApiException(AuthErrorCode.USER_NOT_FOUND));
        if (target.getStatus() == UserStatus.DELETING) {
            throw new ApiException(AuthErrorCode.USER_NOT_FOUND);
        }
        if (target.getId() == adminId || target.getRole() == Role.ADMIN) {
            throw new ApiException(AuthErrorCode.ADMIN_TARGET_FORBIDDEN);
        }
        return target;
    }

    private static String withDays(String reason, int days) {
        String prefix = days + " days";
        return reason == null || reason.isBlank() ? prefix : prefix + ": " + reason;
    }

    private static Instant ts(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    /** % and _ typed by the admin must match themselves, not act as wildcards. */
    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
