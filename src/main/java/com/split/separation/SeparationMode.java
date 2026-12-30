package com.split.separation;

import java.util.List;

/** What the person asked for. The names and the stems are the contract with the worker (worker/separation_core.py). */
public enum SeparationMode {
    /** Voice and music. */
    TWO(List.of("vocals", "music")),
    /** Vocals, drums, bass and the rest: the finer, slower model. */
    FOUR(List.of("vocals", "drums", "bass", "other"));

    private final List<String> stems;

    SeparationMode(List<String> stems) {
        this.stems = stems;
    }

    public List<String> stems() {
        return stems;
    }

    static String storageKey(java.util.UUID separationId, String stem) {
        return "sep/" + separationId + "/" + stem;
    }
}
