package com.split.storage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LocalDiskStorageServiceTest extends StorageServiceContract {

    @TempDir
    Path root;

    private LocalDiskStorageService service;

    @BeforeEach
    void create() {
        service = new LocalDiskStorageService(root.resolve("storage"));
    }

    @Override
    StorageService service() {
        return service;
    }

    @Test
    void nothingIsLeftBesideTheObjectAfterAPut() throws IOException {
        String key = newKey();
        Path source = Files.writeString(work.resolve("a.bin"), "hello");

        service.put(key, source, "audio/mpeg");

        try (var files = Files.walk(root.resolve("storage"))) {
            assertThat(files.filter(Files::isRegularFile).map(p -> p.getFileName().toString()))
                    .noneMatch(name -> name.startsWith(".upload-"));
        }
    }

    @Test
    void aFileOutsideTheRootIsNeverTouchedEvenWithATraversalKey() throws IOException {
        Path outside = Files.writeString(root.resolve("secret.txt"), "top secret");

        try {
            service.open("../secret.txt");
        } catch (IllegalArgumentException expected) {
            // refused before any file access
        }
        try {
            service.delete("../secret.txt");
        } catch (IllegalArgumentException expected) {
            // refused
        }

        assertThat(outside).hasContent("top secret");
    }
}
