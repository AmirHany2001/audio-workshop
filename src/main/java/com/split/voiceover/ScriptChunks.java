package com.split.voiceover;

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts a long text into pieces the speech model can take in one request. It cuts after the end of a sentence where it
 * can, else at a space, and only as a last resort in the middle of a word.
 */
final class ScriptChunks {

    private static final String SENTENCE_ENDS = ".!?؟\n…";

    private ScriptChunks() {
    }

    static List<String> split(String text, int max) {
        List<String> parts = new ArrayList<>();
        int from = 0;
        while (text.length() - from > max) {
            int cut = lastSentenceEnd(text, from, from + max);
            if (cut < 0) {
                int space = text.lastIndexOf(' ', from + max - 1);
                cut = space > from ? space + 1 : from + max;
                if (Character.isHighSurrogate(text.charAt(cut - 1))) {
                    cut--;
                }
            }
            add(parts, text.substring(from, cut));
            from = cut;
        }
        add(parts, text.substring(from));
        return parts;
    }

    /** The position after the last sentence end in the second half of the window, or -1. */
    private static int lastSentenceEnd(String text, int from, int to) {
        for (int i = to - 1; i >= from + (to - from) / 2; i--) {
            if (SENTENCE_ENDS.indexOf(text.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return -1;
    }

    private static void add(List<String> parts, String piece) {
        if (!piece.isBlank()) {
            parts.add(piece.strip());
        }
    }
}
