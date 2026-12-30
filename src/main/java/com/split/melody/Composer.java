package com.split.melody;

/** Whoever writes the notes. An interface so tests never call the real service. */
interface Composer {

    boolean isConfigured();

    Score compose(String model, String lyrics, Choices choices);

    /** The message never holds the lyrics. {@code limitReached}: the service refused because of its quota. */
    class ComposerException extends RuntimeException {
        private final boolean limitReached;

        ComposerException(String message, boolean limitReached) {
            super(message);
            this.limitReached = limitReached;
        }

        boolean limitReached() {
            return limitReached;
        }
    }
}
