package com.split.editing;

import java.nio.file.Path;
import org.springframework.stereotype.Component;

/**
 * The engine until FFmpeg is wired (S1-18). It fails clearly instead of pretending to work, so a job that somehow
 * reaches it ends FAILED with a readable reason.
 */
@Component
class UnavailableEditEngine implements EditEngine {

    @Override
    public EngineResult render(Path source, Path workDir) throws EngineException {
        throw new EngineException("ENGINE_UNAVAILABLE", "The editing engine is not available yet");
    }
}
