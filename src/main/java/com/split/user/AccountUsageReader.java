package com.split.user;

import java.util.Collection;
import java.util.Map;

/**
 * What the clip feature knows about a person, for the admin list. 'user' defines it and the clip feature implements
 * it (like {@link AccountDataEraser}), so the identity code never depends on clips. It exposes counts and sizes only:
 * the administrator does not see what anyone uploaded.
 */
public interface AccountUsageReader {

    /** One entry per id that has any clip; an id missing from the map has none. */
    Map<Long, AccountUsage> usageOf(Collection<Long> userIds);
}
