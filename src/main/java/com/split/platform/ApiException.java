package com.split.platform;

/**
 * Thrown by application code to say "this request failed for this known reason".
 * It carries no HTTP details beyond the error code; GlobalExceptionHandler turns it into the response.
 */
public class ApiException extends RuntimeException {

    private final transient ErrorCode errorCode;
    private final transient Object[] args;

    /** @param args values for the {0}, {1} placeholders of the message */
    public ApiException(ErrorCode errorCode, Object... args) {
        super(errorCode.code());
        this.errorCode = errorCode;
        this.args = args;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Object[] getArgs() {
        return args;
    }
}
