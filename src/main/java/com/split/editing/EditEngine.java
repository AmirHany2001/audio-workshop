package com.split.editing;

import java.nio.file.Path;
import java.util.List;

/**
 * "Turn this source file into the edited result." The application only knows this interface; the FFmpeg
 * implementation comes in S1-18. Implementations must not touch the database: no transaction is open while they work.
 */
public interface EditEngine {

    /** Reads {@code source}, applies the plan, writes the result inside {@code workDir}, and describes it. */
    EngineResult render(Path source, Path workDir, EditPlan plan) throws EngineException;

    /**
     * Joins the files one after another into one standard MP3, each overlapping the next by {@code crossfadeMs}
     * (0 = no overlap). Writes the result inside {@code workDir}.
     */
    default EngineResult merge(List<Path> sources, Path workDir, int crossfadeMs) throws EngineException {
        throw new UnsupportedOperationException("This engine cannot merge");
    }

    /** Convert only (no operations). */
    default EngineResult render(Path source, Path workDir) throws EngineException {
        return render(source, workDir, EditPlan.convertOnly());
    }

    record EngineResult(Path output, long sizeBytes, int durationMs, String contentType) {
    }
}
