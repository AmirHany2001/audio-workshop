package com.split.clip;

import com.split.user.AccountUsage;
import com.split.user.AccountUsageReader;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Counts for the admin list. One query for the whole page of users; no titles, no keys. */
@Component
class ClipAccountUsage implements AccountUsageReader {

    private final JdbcClient jdbc;

    ClipAccountUsage(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Map<Long, AccountUsage> usageOf(Collection<Long> userIds) {
        Map<Long, AccountUsage> usage = new HashMap<>();
        if (userIds.isEmpty()) {
            return usage;
        }
        jdbc.sql("""
                        SELECT owner_id, count(*) AS clips, coalesce(sum(quota_bytes), 0) AS bytes
                          FROM clips
                         WHERE owner_id IN (:ids) AND state <> 'DELETED'
                         GROUP BY owner_id
                        """)
                .param("ids", userIds)
                .query((rs, n) -> {
                    usage.put(rs.getLong("owner_id"), new AccountUsage(rs.getInt("clips"), rs.getLong("bytes")));
                    return null;
                }).list();
        return usage;
    }
}
