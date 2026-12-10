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

    InviteCodeAdminService(InviteCodeGenerator generator, InviteCodes invites, Clock clock) {
        this.generator = generator;
        this.invites = invites;
        this.clock = clock;
    }

    CreatedInviteCode create(Long adminId, CreateInviteCodeRequest request) {
        int maxUses = request == null || request.maxUses() == null ? 1 : request.maxUses();
        Instant expiresAt = request == null || request.expiresInDays() == null
                ? null : clock.instant().plus(Duration.ofDays(request.expiresInDays()));

        String code = generator.next();
        Long id = invites.create(code, maxUses, expiresAt);
        // Who made which invite, never the code itself.
        log.info("Admin {} created invite {} (maxUses={}, expiresAt={})", adminId, id, maxUses, expiresAt);
        return new CreatedInviteCode(code, maxUses, expiresAt);
    }
}
