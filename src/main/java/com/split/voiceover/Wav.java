package com.split.voiceover;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

/** Puts a WAV header on the service's raw audio (16 bit, 24 kHz, mono), so a browser can play it. */
final class Wav {

    private Wav() {
    }

    static byte[] of(byte[] pcm) {
        ByteBuffer wav = ByteBuffer.allocate(44 + pcm.length).order(ByteOrder.LITTLE_ENDIAN);
        wav.put(ascii("RIFF")).putInt(36 + pcm.length).put(ascii("WAVE"));
        wav.put(ascii("fmt ")).putInt(16).putShort((short) 1).putShort((short) 1).putInt(24_000).putInt(48_000)
                .putShort((short) 2).putShort((short) 16);
        wav.put(ascii("data")).putInt(pcm.length).put(pcm);
        return wav.array();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }
}
