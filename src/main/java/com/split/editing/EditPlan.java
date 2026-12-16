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

    /** The trim of this plan, or null. */
    public Trim trim() {
        return ops.stream().filter(Trim.class::isInstance).map(Trim.class::cast).findFirst().orElse(null);
    }
}
