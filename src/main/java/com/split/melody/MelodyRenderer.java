package com.split.melody;

import java.util.Random;

/**
 * Plays a score with synthesized instruments and answers raw audio (16 bit, 24 kHz, mono). No recordings, so no
 * licences. The same score always gives the same bytes.
 */
final class MelodyRenderer {

    static final int RATE = 24_000;
    private static final int BAR = 4;

    private final Choices choices;
    private final float[] out;
    private final double beat;
    private final Random noise = new Random(7);

    private MelodyRenderer(Choices choices, int bars) {
        this.choices = choices;
        this.beat = 60.0 / choices.speed().bpm();
        this.out = new float[(int) ((bars * BAR + 2) * beat * RATE)];
    }

    static byte[] render(Score score) {
        int sung = score.lines().stream().mapToInt(Score::barsOf).sum();
        MelodyRenderer renderer = new MelodyRenderer(score.choices(), sung + 2);   // one bar before and one after
        renderer.play(score);
        return renderer.bytes();
    }

    private void play(Score score) {
        Choices.Maqam maqam = choices.maqam();
        for (int i = 0; i < Score.COUNT_IN_BEATS; i++) {   // "one, two, three, four": the words start after it
            tap(i, i == 0 ? 0.3 : 0.18);
        }
        double at = Score.COUNT_IN_BEATS;
        for (var line : score.lines()) {
            for (int bar = 0; bar < Score.barsOf(line); bar++) {
                accompany(at + bar * BAR);
            }
            double t = at;
            for (Score.Note note : line) {
                lead(t, maqam.pitch(note.degree()), note.beats());
                t += note.beats();
            }
            at += Score.barsOf(line) * BAR;
        }
        lead(at, maqam.pitch(1), BAR);
        sustain(at, maqam.pitch(1) - 12, BAR, 0.14);
        sustain(at, maqam.pitch(5) - 12, BAR, 0.09);
    }

    /** One bar under the melody. Only the tonic and the fifth, which fit every maqam. */
    private void accompany(double at) {
        double low = choices.maqam().pitch(1) - 12;
        double fifth = choices.maqam().pitch(5) - 12;
        boolean lively = choices.mood() == Choices.Mood.JOYFUL;
        switch (choices.style()) {
            case EASTERN -> {   // the maqsoum rhythm; without the sharp strokes when the mood is not joyful
                drum(at, 0.4);
                drum(at + 2, 0.4);
                if (lively) {
                    tap(at + 0.5, 0.16);
                    tap(at + 1.5, 0.16);
                    tap(at + 3, 0.16);
                    tap(at + 2.5, 0.06);
                    tap(at + 3.5, 0.06);
                } else {
                    tap(at + 3, 0.07);
                }
                plucked(at, low, 1.2, 0.1);
                plucked(at + 2, fifth, 1, 0.08);
            }
            case WESTERN -> {
                double[] broken = {low, fifth, low + 12, fifth};
                for (int i = 0; i < 8; i++) {
                    plucked(at + i * 0.5, broken[i % 4], 0.8, 0.09);
                }
                if (lively) {
                    drum(at, 0.3);
                    tap(at + 1, 0.1);
                    drum(at + 2, 0.3);
                    tap(at + 3, 0.1);
                }
            }
            default -> {   // church: a held organ, no drums
                sustain(at, low, BAR, 0.08);
                sustain(at, fifth, BAR, 0.05);
                sustain(at, low + 12, BAR, 0.04);
            }
        }
    }

    private void lead(double at, double pitch, double beats) {
        switch (choices.instrument()) {
            case OUD -> {
                plucked(at, pitch, Math.max(0.5, beats * beat + 0.25), 0.36);
                if (beats >= 2) {   // a long note on a plucked string is struck again, as a player would
                    plucked(at + beats / 2, pitch, beats * beat / 2 + 0.25, 0.22);
                }
            }
            case PIANO -> struck(at, pitch, beats * beat + 0.35, 0.3);
            case ORGAN -> sustain(at, pitch, beats * 0.96, 0.22);
            default -> flute(at, pitch, beats * 0.95, 0.26);
        }
    }

    private static double hertz(double pitch) {
        return 440 * Math.pow(2, (pitch - 69) / 12);
    }

    private void add(int index, double value) {
        if (index >= 0 && index < out.length) {
            out[index] += (float) value;
        }
    }

    private int sample(double beats) {
        return (int) (beats * beat * RATE);
    }

    private void flute(double at, double pitch, double beats, double level) {
        int start = sample(at);
        int length = sample(beats);
        double phase = 0;
        for (int i = 0; i < length; i++) {
            double t = (double) i / RATE;
            double vibrato = 1 + 0.007 * Math.sin(2 * Math.PI * 5.5 * t) * Math.min(1, t / 0.3);
            phase += 2 * Math.PI * hertz(pitch) * vibrato / RATE;
            double envelope = Math.min(1, Math.min(t / 0.04, (length - i) / (RATE * 0.06)));
            add(start + i, level * envelope * (Math.sin(phase) + 0.2 * Math.sin(2 * phase) + 0.06 * Math.sin(3 * phase)));
        }
    }

    private void sustain(double at, double pitch, double beats, double level) {
        int start = sample(at);
        int length = sample(beats);
        double step = 2 * Math.PI * hertz(pitch) / RATE;
        for (int i = 0; i < length; i++) {
            double envelope = Math.min(1, Math.min(i / (RATE * 0.05), (length - i) / (RATE * 0.08)));
            double p = step * i;
            add(start + i, level * envelope
                    * (Math.sin(p) + 0.5 * Math.sin(2 * p) + 0.25 * Math.sin(3 * p) + 0.12 * Math.sin(4 * p)));
        }
    }

    private void struck(double at, double pitch, double seconds, double level) {
        int start = sample(at);
        int length = (int) (seconds * RATE);
        double step = 2 * Math.PI * hertz(pitch) / RATE;
        for (int i = 0; i < length; i++) {
            double envelope = Math.min(1, Math.min(i / (RATE * 0.005), (length - i) / (RATE * 0.05)))
                    * Math.exp(-2.5 * i / RATE);
            double p = step * i;
            add(start + i, level * envelope * (Math.sin(p) + 0.4 * Math.sin(2 * p) + 0.15 * Math.sin(3 * p)));
        }
    }

    /** A plucked string (Karplus-Strong): noise that goes round a delay line one period long and softens. */
    private void plucked(double at, double pitch, double seconds, double level) {
        double period = RATE / hertz(pitch);
        // a ring longer than the period by one sample, read a fraction back, so quarter tones stay in tune
        float[] ring = new float[(int) period + 2];
        for (int i = 0; i < ring.length; i++) {
            ring[i] = noise.nextFloat() * 2 - 1;
        }
        int start = sample(at);
        int length = (int) (seconds * RATE);
        double delay = period - 0.5;   // the averaging below adds half a sample
        for (int i = 0; i < length; i++) {
            double back = i - delay;
            int whole = (int) Math.floor(back);
            double part = back - whole;
            float a = ring[Math.floorMod(whole, ring.length)];
            float b = ring[Math.floorMod(whole + 1, ring.length)];
            float c = ring[Math.floorMod(whole - 1, ring.length)];
            float d = (float) (a * (1 - part) + b * part);
            float e = (float) (c * (1 - part) + a * part);
            float value = i < period ? ring[i % ring.length] : (float) (0.497 * (d + e));
            ring[i % ring.length] = value;
            add(start + i, level * value * Math.min(1, Math.min(i / 48.0, (length - i) / (RATE * 0.04))));
        }
    }

    private void drum(double at, double level) {
        int start = sample(at);
        double phase = 0;
        for (int i = 0; i < RATE / 4; i++) {
            double t = (double) i / RATE;
            phase += 2 * Math.PI * (60 + 70 * Math.exp(-t * 30)) / RATE;
            add(start + i, level * Math.sin(phase) * Math.exp(-t * 14));
        }
    }

    private void tap(double at, double level) {
        int start = sample(at);
        double last = 0;
        for (int i = 0; i < RATE / 11; i++) {
            double x = noise.nextDouble() * 2 - 1;
            add(start + i, level * (x - last) * Math.exp(-55.0 * i / RATE));
            last = x;
        }
    }

    private byte[] bytes() {
        float peak = 0.0001f;
        for (float value : out) {
            peak = Math.max(peak, Math.abs(value));
        }
        byte[] pcm = new byte[out.length * 2];
        for (int i = 0; i < out.length; i++) {
            int value = Math.round(out[i] / peak * 29_000);
            pcm[2 * i] = (byte) value;
            pcm[2 * i + 1] = (byte) (value >> 8);
        }
        return pcm;
    }
}
