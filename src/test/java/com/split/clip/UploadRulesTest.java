package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.platform.ApiException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class UploadRulesTest {

    @ParameterizedTest
    @ValueSource(strings = {"a.mp3", "A.MP3", "x.wav", "x.mp4", "x.m4a", "C:\\folder\\song.mp3", "../../etc/x.mp3"})
    void allowedExtensionsPass(String name) {
        assertThat(UploadRules.kindOf(name)).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"a.exe", "a.mp3.exe", "mp3", ".mp3x", "", "a.ogg", "a.", "a.html"})
    void otherNamesAreRefused(String name) {
        assertThatThrownBy(() -> UploadRules.kindOf(name)).isInstanceOf(ApiException.class);
    }

    @Test
    void theNameBecomesASafeShortTitle() {
        assertThat(UploadRules.title("C:\\Users\\me\\My Song.mp3")).isEqualTo("My Song");
        assertThat(UploadRules.title("../../etc/passwd.mp3")).isEqualTo("passwd");
        assertThat(UploadRules.title("a\u0000b\nc.mp3")).isEqualTo("abc");
        assertThat(UploadRules.title(".mp3")).isEqualTo(".mp3");   // a dot-file with no stem keeps its name
        assertThat(UploadRules.title("x".repeat(500) + ".mp3")).hasSize(200);
        assertThat(UploadRules.title("   .wav")).isNotBlank();
        assertThat(UploadRules.displayFilename(null)).isEqualTo("upload");
    }

    @Test
    void magicBytesMustMatchTheKind(@TempDir Path dir) throws Exception {
        Path id3 = write(dir, "id3", "ID3\u0004\u0000\u0000\u0000\u0000\u0000\u0000\u0000\u0000");
        Path wav = write(dir, "wav", "RIFF\u0000\u0000\u0000\u0000WAVEfmt ");
        Path mp4 = write(dir, "mp4", "\u0000\u0000\u0000\u0018ftypmp42\u0000\u0000");
        Path sync = dir.resolve("sync");
        Files.write(sync, new byte[] {(byte) 0xFF, (byte) 0xFB, (byte) 0x90, 0, 0, 0, 0, 0, 0, 0, 0, 0});
        Path text = write(dir, "text", "hello, I am not audio");
        Path shorter = write(dir, "short", "ID3");

        UploadRules.requireMagicBytes(id3, UploadRules.Kind.MP3);
        UploadRules.requireMagicBytes(sync, UploadRules.Kind.MP3);
        UploadRules.requireMagicBytes(wav, UploadRules.Kind.WAV);
        UploadRules.requireMagicBytes(mp4, UploadRules.Kind.MP4);
        assertThatThrownBy(() -> UploadRules.requireMagicBytes(text, UploadRules.Kind.MP3)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UploadRules.requireMagicBytes(id3, UploadRules.Kind.WAV)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UploadRules.requireMagicBytes(wav, UploadRules.Kind.MP4)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> UploadRules.requireMagicBytes(shorter, UploadRules.Kind.MP3)).isInstanceOf(ApiException.class);
    }

    private static Path write(Path dir, String name, String content) throws Exception {
        Path file = dir.resolve(name);
        Files.write(file, content.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        return file;
    }
}
