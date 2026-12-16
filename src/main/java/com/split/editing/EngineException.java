package com.split.editing;

/** The engine could not produce a result. The code is stored on the clip, so it is a short stable word. */
public class EngineException extends Exception {

    private final String code;

    public EngineException(String code, String message) {
        super(message);
        this.code = code;
    }

    public EngineException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
