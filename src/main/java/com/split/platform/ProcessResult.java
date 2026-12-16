package com.split.platform;

/**
 * What a finished child process left behind. {@code exitCode} is the program's own exit status (0 = success) and is
 * -1 when the process was killed because of the timeout. {@code stderrTail} is only the last few KB of stderr (for the
 * log, never for the user). {@code stdout} holds at most the limit that was asked for; {@code stdoutTruncated} says
 * the program wrote more.
 */
public record ProcessResult(int exitCode, boolean timedOut, String stderrTail, byte[] stdout,
        boolean stdoutTruncated) {

    public boolean succeeded() {
        return !timedOut && exitCode == 0;
    }

    @Override
    public String toString() {
        // Never print stdout or stderr here: they can contain file paths or user data.
        return "ProcessResult[exitCode=" + exitCode + ", timedOut=" + timedOut + ", stdoutBytes=" + stdout.length
                + ", stdoutTruncated=" + stdoutTruncated + "]";
    }
}
