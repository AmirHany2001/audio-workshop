package com.split.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * One set of rules that EVERY storage adapter must obey. Each adapter has a small subclass that only says how to build
 * it. If the local folder and MinIO (and R2) all pass the same tests, they behave the same.
 */
abstract class StorageServiceContract {

    @TempDir
    Path work;

    private final List<String> created = new ArrayList<>();

    abstract StorageService service();

    /** Keys unique to one run, under a prefix, so tests never meet leftovers of an earlier run. */
    String newKey() {
        String key = "contract-test/" + UUID.randomUUID();
        created.add(key);
        return key;
    }

    @AfterEach
    void cleanUp() {
        created.forEach(key -> service().delete(key));
    }

    private Path file(byte[] content) throws IOException {
        Path path = Files.createTempFile(work, "in-", ".bin");
        Files.write(path, content);
        return path;
    }

    private static byte[] read(InputStream in) throws IOException {
        try (in) {
            return in.readAllBytes();
        }
    }

    private static byte[] bytes(int size) {
        byte[] data = new byte[size];
        new Random(42).nextBytes(data);
        return data;
    }

    @Test
    void whatIsStoredComesBackUnchanged() throws IOException {
        String key = newKey();
        byte[] content = bytes(5000);

        service().put(key, file(content), "audio/mpeg");

        assertThat(read(service().open(key))).isEqualTo(content);
    }

    @Test
    void storingAgainUnderTheSameKeyReplacesTheObject() throws IOException {
        String key = newKey();
        service().put(key, file("first".getBytes(StandardCharsets.UTF_8)), "audio/mpeg");
        service().put(key, file("second".getBytes(StandardCharsets.UTF_8)), "audio/mpeg");

        assertThat(read(service().open(key))).isEqualTo("second".getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void anEmptyFileCanBeStored() throws IOException {
        String key = newKey();
        service().put(key, file(new byte[0]), "audio/mpeg");

        assertThat(read(service().open(key))).isEmpty();
        assertThat(service().exists(key)).isTrue();
    }

    @Test
    void existsFollowsPutAndDelete() throws IOException {
        String key = newKey();
        assertThat(service().exists(key)).isFalse();

        service().put(key, file(bytes(10)), "audio/mpeg");
        assertThat(service().exists(key)).isTrue();

        service().delete(key);
        assertThat(service().exists(key)).isFalse();
    }

    @Test
    void deletingAKeyThatIsNotThereIsNotAnError() {
        String key = newKey();

        assertThatCode(() -> service().delete(key)).doesNotThrowAnyException();
        assertThatCode(() -> service().delete(key)).doesNotThrowAnyException();
    }

    @Test
    void openingAMissingKeyIsANotFound() {
        String key = newKey();

        assertThatThrownBy(() -> service().open(key)).isInstanceOf(StorageNotFoundException.class);
        assertThatThrownBy(() -> service().openRange(key, 0, 10)).isInstanceOf(StorageNotFoundException.class);
    }

    @Test
    void aRangeReturnsExactlyThoseBytes() throws IOException {
        String key = newKey();
        byte[] content = bytes(1000);
        service().put(key, file(content), "audio/mpeg");

        byte[] middle = read(service().openRange(key, 100, 50));
        byte[] start = read(service().openRange(key, 0, 1));
        byte[] last = read(service().openRange(key, 999, 1));

        assertThat(middle).isEqualTo(java.util.Arrays.copyOfRange(content, 100, 150));
        assertThat(start).isEqualTo(java.util.Arrays.copyOfRange(content, 0, 1));
        assertThat(last).isEqualTo(java.util.Arrays.copyOfRange(content, 999, 1000));
    }

    @Test
    void aRangeThatRunsPastTheEndIsCutAtTheEnd() throws IOException {
        String key = newKey();
        byte[] content = bytes(1000);
        service().put(key, file(content), "audio/mpeg");

        assertThat(read(service().openRange(key, 900, 5000))).isEqualTo(java.util.Arrays.copyOfRange(content, 900, 1000));
    }

    @Test
    void aRangeStartingAtOrPastTheEndIsRefused() throws IOException {
        String key = newKey();
        service().put(key, file(bytes(1000)), "audio/mpeg");

        assertThatThrownBy(() -> service().openRange(key, 1000, 10)).isInstanceOf(StorageException.class)
                .isNotInstanceOf(StorageNotFoundException.class);
        assertThatThrownBy(() -> service().openRange(key, 5000, 10)).isInstanceOf(StorageException.class);
    }

    @Test
    void nonsenseRangesAreProgrammingErrors() {
        String key = newKey();

        assertThatThrownBy(() -> service().openRange(key, -1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service().openRange(key, 0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../escape", "a/../../escape", "/absolute", "a//b", "a/./b", "a\\b", "", "..", ".hidden",
            "a/b/", "name with space", "caf\u00e9", "a\u0000b", "a..b"})
    void unsafeKeysAreRefusedByEveryOperation(String key) throws IOException {
        Path source = file(bytes(10));

        assertThatThrownBy(() -> service().put(key, source, "audio/mpeg")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service().open(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service().openRange(key, 0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service().delete(key)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service().exists(key)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aTooLongKeyIsRefused() throws IOException {
        String key = "k".repeat(201);

        assertThatThrownBy(() -> service().exists(key)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aTwentyMegabyteFileSurvivesTheRoundTrip() throws Exception {
        String key = newKey();
        Path big = Files.createTempFile(work, "big-", ".bin");
        Random random = new Random(7);
        byte[] block = new byte[1024 * 1024];
        try (OutputStream out = Files.newOutputStream(big)) {
            for (int i = 0; i < 20; i++) {
                random.nextBytes(block);
                out.write(block);
            }
        }
        String expected = sha256(Files.newInputStream(big));

        service().put(key, big, "audio/mpeg");

        assertThat(sha256(service().open(key))).isEqualTo(expected);
    }

    private static String sha256(InputStream in) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (DigestInputStream stream = new DigestInputStream(in, digest)) {
            stream.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
