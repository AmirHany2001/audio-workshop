package com.split.clip;

import com.split.platform.ApiException;

/** The one rule for a title the user types (a rename, the name of a merge or a mix). */
public final class ClipTitles {

    public static final int MAX = 200;

    private ClipTitles() {
    }

    /**
     * The title without control characters or surrounding blanks.
     *
     * @throws ApiException CLIP_INVALID_TITLE when nothing is left or it is longer than 200 characters
     */
    public static String clean(String raw) {
        String title = raw == null ? "" : raw.replaceAll("\\p{Cntrl}", "").strip();
        if (title.isEmpty() || title.codePointCount(0, title.length()) > MAX) {
            throw new ApiException(ClipErrorCode.CLIP_INVALID_TITLE);
        }
        return title;
    }

    /** Like {@link #clean} but a title that was not given (or is only blanks) becomes {@code fallback}. */
    public static String cleanOrDefault(String raw, String fallback) {
        return raw == null || raw.replaceAll("\\p{Cntrl}", "").isBlank() ? fallback : clean(raw);
    }
}
