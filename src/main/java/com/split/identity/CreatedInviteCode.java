package com.split.identity;

import java.time.Instant;

/** The ONLY time the code in clear text exists: only its hash is stored. toString keeps it out of logs. */
public record CreatedInviteCode(String code, int maxUses, Instant expiresAt) {

    @Override
    public String toString() {
        return "CreatedInviteCode[code=***, maxUses=" + maxUses + ", expiresAt=" + expiresAt + "]";
    }
}
