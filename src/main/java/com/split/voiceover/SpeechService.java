package com.split.voiceover;

/** The service that turns text into speech. An interface so tests never call the real one. */
interface SpeechService {

    boolean isConfigured();

    /** Raw audio of the text: 16 bit, 24 kHz, mono, no header. */
    byte[] synthesize(String model, Voice voice, String text);

    /** {@code limitReached}: the service refused because of its quota, so another model or a later try may work. */
    class SpeechException extends RuntimeException {
        private final boolean limitReached;

        SpeechException(String message, boolean limitReached) {
            super(message);
            this.limitReached = limitReached;
        }

        boolean limitReached() {
            return limitReached;
        }
    }
}
