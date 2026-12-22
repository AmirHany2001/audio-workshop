package com.split.editing;

import java.util.List;

/**
 * What the engine is asked to do. {@code sourceIsStandardMp3} is true when the source is a result of an earlier edit
 * (already 44.1 kHz stereo MP3 192k), so a trim alone can cut it without decoding and encoding it again.
 */
public record EditPlan(List<Operation> ops, boolean sourceIsStandardMp3) {

    public static EditPlan convertOnly() {
        return new EditPlan(List.of(), false);
    }

    private <T extends Operation> T find(Class<T> type) {
        return ops.stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }

    /** The trim of this plan, or null. */
    public Trim trim() {
        return find(Trim.class);
    }

    public Speed speed() {
        return find(Speed.class);
    }

    public Fade fade() {
        return find(Fade.class);
    }

    public Volume volume() {
        return find(Volume.class);
    }

    public boolean normalize() {
        return find(Normalize.class) != null;
    }

    public Pitch pitch() {
        return find(Pitch.class);
    }

    public boolean reverse() {
        return find(Reverse.class) != null;
    }

    public Loop loop() {
        return find(Loop.class);
    }

    public Eq eq() {
        return find(Eq.class);
    }

    public Echo echo() {
        return find(Echo.class);
    }

    public NoiseGate noiseGate() {
        return find(NoiseGate.class);
    }

    public Compressor compressor() {
        return find(Compressor.class);
    }

    public Chorus chorus() {
        return find(Chorus.class);
    }

    public Denoise denoise() {
        return find(Denoise.class);
    }

    /** True when the audio must be decoded and filtered (anything but a plain trim or convert). */
    public boolean needsFilters() {
        return ops.stream().anyMatch(op -> !(op instanceof Trim));
    }

    /**
     * How long the result will be, given how long the part after the trim is: speed, then the loop, then the echo,
     * whose last repeat rings on for one delay after the audio ends (FFmpeg's aecho adds that tail, measured).
     */
    public long resultLengthMs(long afterTrimMs) {
        Speed speed = speed();
        long ms = speed == null ? afterTrimMs : Math.round(afterTrimMs / speed.factor());
        Loop loop = loop();
        if (loop != null) {
            ms *= loop.times();
        }
        Echo echo = echo();
        return echo == null ? ms : ms + echo.delayMs();
    }
}
