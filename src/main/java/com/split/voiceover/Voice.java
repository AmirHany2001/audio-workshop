package com.split.voiceover;

/** The two voices the author chose by ear. The value is the service's own name for the voice. */
public enum Voice {
    IAPETUS("Iapetus"), ACHIRD("Achird");

    private final String serviceName;

    Voice(String serviceName) {
        this.serviceName = serviceName;
    }

    String serviceName() {
        return serviceName;
    }
}
