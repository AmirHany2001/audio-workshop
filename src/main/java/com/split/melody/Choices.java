package com.split.melody;

/** What the person chooses for a melody. AUTO in any of them leaves that one to the composer. */
public record Choices(Mood mood, Speed speed, Style style, Instrument instrument, Maqam maqam) {

    public enum Mood { AUTO, JOYFUL, CALM, SAD }

    public enum Speed {
        AUTO(0), SLOW(72), MEDIUM(96), FAST(126);

        private final int bpm;

        Speed(int bpm) {
            this.bpm = bpm;
        }

        int bpm() {
            return bpm;
        }
    }

    public enum Style { AUTO, EASTERN, WESTERN, CHURCH }

    public enum Instrument { AUTO, NAY, OUD, PIANO, ORGAN }

    /**
     * The scale of each maqam: its tonic as a MIDI number and the steps of one octave in semitones above it (a half is
     * a quarter tone).
     */
    public enum Maqam {
        AUTO(0),
        RAST(60, 0, 2, 3.5, 5, 7, 9, 10.5),
        BAYATI(62, 0, 1.5, 3, 5, 7, 8, 10),
        SABA(62, 0, 1.5, 3, 4, 7, 8, 10),
        SIKAH(63.5, 0, 1.5, 3.5, 5.5, 7, 8.5, 10.5),
        HIJAZ(62, 0, 1, 4, 5, 7, 8, 10),
        NAHAWAND(62, 0, 2, 3, 5, 7, 8, 11),
        KURD(62, 0, 1, 3, 5, 7, 8, 10),
        AJAM(60, 0, 2, 4, 5, 7, 9, 11);

        private final double tonic;
        private final double[] steps;

        Maqam(double tonic, double... steps) {
            this.tonic = tonic;
            this.steps = steps;
        }

        /** The pitch of a degree as a MIDI number: 1 is the tonic, 8 the octave above, 0 the note below the tonic. */
        double pitch(int degree) {
            int from = degree - 1;
            return tonic + 12 * Math.floorDiv(from, 7) + steps[Math.floorMod(from, 7)];
        }
    }

    boolean complete() {
        return mood != Mood.AUTO && speed != Speed.AUTO && style != Style.AUTO && instrument != Instrument.AUTO
                && maqam != Maqam.AUTO;
    }

    /** Every choice the person made stays theirs; only AUTO takes the composer's answer. */
    Choices filledFrom(Choices composed) {
        return new Choices(mood == Mood.AUTO ? composed.mood : mood, speed == Speed.AUTO ? composed.speed : speed,
                style == Style.AUTO ? composed.style : style,
                instrument == Instrument.AUTO ? composed.instrument : instrument,
                maqam == Maqam.AUTO ? composed.maqam : maqam);
    }
}
