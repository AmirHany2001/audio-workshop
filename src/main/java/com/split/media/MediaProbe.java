package com.split.media;

import java.nio.file.Path;

/** Port: look inside a media file. The adapter is {@link FfprobeMediaProbe}; job tests use a fake. */
public interface MediaProbe {

    /**
     * @return what the file contains; {@code hasAudio=false} for a valid file with no audio stream (a silent video)
     * @throws MediaProbeException the file is not readable media, or the probe tool failed or timed out
     */
    MediaInfo probe(Path file);
}
