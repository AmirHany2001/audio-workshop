package com.split.melody;

import java.util.List;

/** A composed melody: what was used, and the lines of notes, one note for each syllable. */
record Score(Choices choices, List<List<Note>> lines) {

    /** {@code degree} of the maqam (1 = tonic), {@code beats} of the note. */
    record Note(int degree, double beats) {
    }

    private static final int MAX_LINES = 80;
    private static final int MAX_NOTES = 700;
    private static final double MAX_SECONDS = 360;
    private static final int BAR = 4;

    /** The composer is a language model: nothing it says is used before it is checked. */
    Score {
        if (lines == null || lines.isEmpty() || lines.size() > MAX_LINES || !choices.complete()) {
            throw new IllegalArgumentException("Not a melody");
        }
        int notes = 0;
        for (List<Note> line : lines) {
            if (line.isEmpty()) {
                throw new IllegalArgumentException("An empty line");
            }
            for (Note note : line) {
                if (note.degree() < -3 || note.degree() > 12 || !(note.beats() >= 0.25 && note.beats() <= 8)) {
                    throw new IllegalArgumentException("A note out of range");
                }
                notes++;
            }
        }
        if (notes > MAX_NOTES) {
            throw new IllegalArgumentException("Too many notes");
        }
        double beats = lines.stream().mapToDouble(Score::barsOf).sum() * BAR;
        if (beats * 60 / choices.speed().bpm() > MAX_SECONDS) {
            throw new IllegalArgumentException("Too long");
        }
    }

    /** A line takes whole bars of four beats, so the rhythm underneath stays even. */
    static int barsOf(List<Note> line) {
        return (int) Math.ceil(line.stream().mapToDouble(Note::beats).sum() / BAR - 1e-9);
    }
}
