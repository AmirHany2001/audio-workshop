package com.split.identity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class InviteCodeAdminService {

    private static final Logger log = LoggerFactory.getLogger(InviteCodeAdminService.class);

    private final InviteCodeGenerator generator;
    private final InviteCodes invites;
    private final Clock clock;
    private final AdminAudit audit;

    InviteCodeAdminService(InviteCodeGenerator generator, InviteCodes invites, Clock clock, AdminAudit audit) {
        this.audit = audit;
        this.generator = generator;
        this.invites = invites;
        this.clock = clock;
    }

    CreatedInviteCode create(long adminId, CreateInviteCodeRequest request) {
        int maxUses = request == null || request.maxUses() == null ? 1 : request.maxUses();
        Instant expiresAt = request == null || request.expiresInDays() == null
                ? null : clock.instant().plus(Duration.ofDays(request.expiresInDays()));

        String code = generator.next();
        Long id = invites.create(code, maxUses, expiresAt, request == null ? null : request.note());
        audit.record(adminId, "INVITE_CREATE", null, null, request == null ? null : request.note());
        // Who made which invite, never the code itself.
        log.info("Admin {} created invite {} (maxUses={}, expiresAt={})", adminId, id, maxUses, expiresAt);
        return new CreatedInviteCode(code, maxUses, expiresAt);
    }

    java.util.List<AdminDtos.InviteEntry> list() {
        return invites.list();
    }

    void revoke(long adminId, long inviteId) {
        if (!invites.revoke(inviteId)) {
            throw new com.split.platform.ApiException(AuthErrorCode.ADMIN_ITEM_NOT_FOUND);
        }
        audit.record(adminId, "INVITE_REVOKE", null, null, "invite " + inviteId);
    }
}
