package com.split.platform;

/** Keeps only the LAST {@code capacity} bytes written to it: enough to see how a program failed, never unbounded. */
final class RingBuffer {

    private final byte[] data;
    private int next;       // where the next byte goes
    private boolean full;   // the buffer has wrapped around at least once

    RingBuffer(int capacity) {
        this.data = new byte[capacity];
    }

    synchronized void write(byte[] bytes, int offset, int length) {
        for (int i = 0; i < length; i++) {
            data[next] = bytes[offset + i];
            next = (next + 1) % data.length;
            if (next == 0) {
                full = true;
            }
        }
    }

    /** The kept bytes, oldest first. */
    synchronized byte[] toByteArray() {
        if (!full) {
            return java.util.Arrays.copyOf(data, next);
        }
        byte[] out = new byte[data.length];
        System.arraycopy(data, next, out, 0, data.length - next);
        System.arraycopy(data, 0, out, data.length - next, next);
        return out;
    }
}
