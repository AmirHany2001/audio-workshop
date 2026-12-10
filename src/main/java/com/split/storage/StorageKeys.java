package com.split.storage;

import java.util.regex.Pattern;

/**
 * The one rule every adapter applies to a key. Keys are server-made ("src/<uuid>", "out/<uuid>"), so a key that does
 * not look like that is a bug or an attack. The local adapter turns a key into a file path, so "..", a leading "/" or
 * a backslash would let a key escape the storage folder (path traversal). The S3 adapter applies the same rule so the
 * two behave the same.
 */
final class StorageKeys {

    private static final int MAX_LENGTH = 200;
    private static final Pattern SAFE_SEGMENT = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*");

    private StorageKeys() {
    }

    /** @return the key, or throws {@link IllegalArgumentException} (a programming error, not a storage failure) */
    static String require(String key) {
        if (key == null || key.isEmpty() || key.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        for (String segment : key.split("/", -1)) {
            if (!SAFE_SEGMENT.matcher(segment).matches() || segment.contains("..")) {
                throw new IllegalArgumentException("Invalid storage key");
            }
        }
        return key;
    }
}
