package com.split.clip;

import com.split.platform.ApiException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * The cheap checks on an upload, before ffprobe: the extension is on the allowlist, and the first bytes of the file
 * really look like that kind of file. The extension alone proves nothing (anyone can rename a file), the first bytes
 * are harder to fake by accident. ffprobe is the final judge afterwards.
 */
final class UploadRules {

    enum Kind { MP3, WAV, MP4 }

    /** Extension -> what the content must look like. mp4 and m4a are the same container family. */
    private static final Map<String, Kind> ALLOWED = Map.of("mp3", Kind.MP3, "wav", Kind.WAV, "mp4", Kind.MP4,
            "m4a", Kind.MP4);

    private static final int TITLE_MAX = 200;
    private static final int FILENAME_MAX = 255;

    private UploadRules() {
    }

    /** The allowed kind for this file name, or UPLOAD_TYPE_UNSUPPORTED. The name is never used as a path. */
    static Kind kindOf(String filename) {
        String name = baseName(filename);
        int dot = name.lastIndexOf('.');
        Kind kind = dot < 0 ? null : ALLOWED.get(name.substring(dot + 1).toLowerCase(Locale.ROOT));
        if (kind == null) {
            throw new ApiException(ClipErrorCode.UPLOAD_TYPE_UNSUPPORTED);
        }
        return kind;
    }

    /** Reads the first bytes of the stored upload and checks them against the kind the extension promised. */
    static void requireMagicBytes(Path file, Kind kind) throws IOException {
        byte[] head = new byte[12];
        int read;
        try (InputStream in = Files.newInputStream(file)) {
            read = in.readNBytes(head, 0, head.length);
        }
        boolean ok = read >= 12 && switch (kind) {
            case MP3 -> startsWith(head, "ID3") || (unsigned(head[0]) == 0xFF && (unsigned(head[1]) & 0xE0) == 0xE0);
            case WAV -> startsWith(head, "RIFF") && at(head, 8, "WAVE");
            case MP4 -> at(head, 4, "ftyp");
        };
        if (!ok) {
            throw new ApiException(ClipErrorCode.UPLOAD_TYPE_UNSUPPORTED);
        }
    }

    /** Display title: the file name without folders, control characters or surrounding blanks, cut to 200. */
    static String title(String filename) {
        String name = cleaned(baseName(filename));
        int dot = name.lastIndexOf('.');
        String stem = dot > 0 ? name.substring(0, dot) : name;
        stem = stem.strip();
        if (stem.isEmpty()) {
            stem = "Untitled";
        }
        return cut(stem, TITLE_MAX);
    }

    /** The name as the user's browser sent it, kept for display only, cleaned and cut to 255. */
    static String displayFilename(String filename) {
        String name = cleaned(baseName(filename)).strip();
        return cut(name.isEmpty() ? "upload" : name, FILENAME_MAX);
    }

    private static String baseName(String filename) {
        if (filename == null) {
            return "";
        }
        int slash = Math.max(filename.lastIndexOf('/'), filename.lastIndexOf('\\'));
        return slash < 0 ? filename : filename.substring(slash + 1);
    }

    private static String cleaned(String value) {
        return value.replaceAll("\\p{Cntrl}", "");
    }

    private static String cut(String value, int max) {
        return value.codePointCount(0, value.length()) <= max ? value
                : value.substring(0, value.offsetByCodePoints(0, max));
    }

    private static int unsigned(byte b) {
        return b & 0xFF;
    }

    private static boolean startsWith(byte[] head, String text) {
        return at(head, 0, text);
    }

    private static boolean at(byte[] head, int offset, String text) {
        for (int i = 0; i < text.length(); i++) {
            if (head[offset + i] != (byte) text.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
