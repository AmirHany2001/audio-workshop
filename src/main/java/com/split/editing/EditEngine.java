package com.split.editing;

import java.nio.file.Path;

/**
 * "Turn this source file into the edited result." The application only knows this interface; the FFmpeg
 * implementation comes in S1-18. Implementations must not touch the database: no transaction is open while they work.
 */
public interface EditEngine {

    /** Reads {@code source}, writes the result inside {@code workDir}, and describes it. */
    EngineResult render(Path source, Path workDir) throws EngineException;

    record EngineResult(Path output, long sizeBytes, int durationMs, String contentType) {
    }
}
