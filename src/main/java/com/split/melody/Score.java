package com.split.melody;

import java.util.ArrayList;
import java.util.List;

/** A composed melody: what was used, and the lines of notes, one note for each syllable. */
record Score(Choices choices, List<List<Note>> lines) {

    /**
     * {@code degree} of the maqam (1 = tonic), {@code beats} of the note, and the syllable sung on it;
     * {@code wordEnd} is true for the last syllable of a word.
     */
    record Note(int degree, double beats, String syllable, boolean wordEnd) {

        private static final int MAX_SYLLABLE = 20;

        Note {
            syllable = syllable == null ? "" : syllable.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
            if (syllable.length() > MAX_SYLLABLE) {
                syllable = syllable.substring(0, MAX_SYLLABLE);
            }
        }

        Note(int degree, double beats) {
            this(degree, beats, "", true);
        }
    }

    /** One syllable and when it is heard, in milliseconds from the start of the audio. */
    record Timed(String text, int startMs, int durationMs, boolean wordEnd) {
    }

    private static final int MAX_LINES = 80;
    private static final int MAX_NOTES = 700;
    private static final double MAX_SECONDS = 360;
    private static final int BAR = 4;
    /** Beats of silence, at least, after every line, to breathe. */
    private static final double BREATH = 1;
    /** The bar of clicks before the first word. */
    static final int COUNT_IN_BEATS = BAR;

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

    /** When each syllable is heard: the same clock as {@link MelodyRenderer}. */
    List<List<Timed>> timeline() {
        double beatMs = 60_000.0 / choices.speed().bpm();
        List<List<Timed>> timed = new ArrayList<>();
        double at = COUNT_IN_BEATS;
        for (List<Note> line : lines) {
            List<Timed> syllables = new ArrayList<>();
            double t = at;
            for (Note note : line) {
                syllables.add(new Timed(note.syllable(), (int) Math.round(t * beatMs),
                        (int) Math.round(note.beats() * beatMs), note.wordEnd()));
                t += note.beats();
            }
            timed.add(syllables);
            at += barsOf(line) * BAR;
        }
        return timed;
    }

    /** A line takes whole bars of four beats, with room to breathe, so the rhythm underneath stays even. */
    static int barsOf(List<Note> line) {
        return (int) Math.ceil((line.stream().mapToDouble(Note::beats).sum() + BREATH) / BAR - 1e-9);
    }
}
