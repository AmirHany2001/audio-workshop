package com.split.storage;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;

/** Files in a folder. For tests and local runs. Even with a safe key, the final path is checked to stay inside the root. */
class LocalDiskStorageService implements StorageService {

    private final Path root;

    LocalDiskStorageService(Path root) {
        this.root = root.toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.root);
        } catch (IOException e) {
            throw new StorageException("Cannot create the storage folder", e);
        }
    }

    @Override
    public void put(String key, Path file, String contentType) {
        Path target = pathOf(key);
        try {
            Files.createDirectories(target.getParent());
            // Copy to a temporary name and move, so a reader never sees a half-written object.
            Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
            try {
                Files.copy(file, temp, StandardCopyOption.REPLACE_EXISTING);
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new StorageException("Could not store the object", e);
        }
    }

    @Override
    public InputStream open(String key) {
        try {
            return Files.newInputStream(pathOf(key));
        } catch (NoSuchFileException e) {
            throw new StorageNotFoundException(key);
        } catch (IOException e) {
            throw new StorageException("Could not read the object", e);
        }
    }

    @Override
    public InputStream openRange(String key, long offset, long length) {
        requireRange(offset, length);
        Path path = pathOf(key);
        try {
            SeekableByteChannel channel = Files.newByteChannel(path, StandardOpenOption.READ);
            try {
                if (offset >= channel.size()) {
                    throw new StorageException("Range not satisfiable");
                }
                channel.position(offset);
            } catch (IOException | RuntimeException e) {
                channel.close();
                throw e;
            }
            return new BoundedInputStream(Channels.newInputStream(channel), length);
        } catch (NoSuchFileException e) {
            throw new StorageNotFoundException(key);
        } catch (IOException e) {
            throw new StorageException("Could not read the object", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(pathOf(key));
        } catch (IOException e) {
            throw new StorageException("Could not delete the object", e);
        }
    }

    @Override
    public boolean exists(String key) {
        return Files.isRegularFile(pathOf(key));
    }

    private Path pathOf(String key) {
        Path path = root.resolve(StorageKeys.require(key)).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        return path;
    }

    static void requireRange(long offset, long length) {
        if (offset < 0 || length <= 0) {
            throw new IllegalArgumentException("Invalid range");
        }
    }
}
