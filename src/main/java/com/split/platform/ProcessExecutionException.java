package com.split.platform;

/** The program could not be started at all (not installed, not executable, bad working directory). */
public class ProcessExecutionException extends RuntimeException {

    public ProcessExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
