package com.split.storage;

import java.net.URI;
import java.time.Duration;
import java.io.InputStream;
import java.nio.file.Path;

/**
 * Where audio files live. The rest of the application only knows this interface, so the place (a folder, MinIO,
 * Cloudflare R2) is a configuration choice. Keys are made by the server (for example "src/" + a UUID); every
 * implementation refuses unsafe keys (see {@link StorageKeys}).
 */
public interface StorageService {

    /** Stores the file under the key, replacing an object that already has it. Reads from disk, never into memory. */
    void put(String key, Path file, String contentType);

    /** The whole object. The caller closes the stream. Missing key: {@link StorageNotFoundException}. */
    InputStream open(String key);

    /**
     * Part of the object: {@code length} bytes starting at {@code offset}. A length that runs past the end is cut at
     * the end. An offset at or past the end is a {@link StorageException}. Missing key: {@link StorageNotFoundException}.
     */
    InputStream openRange(String key, long offset, long length);

    /** Removes the object. A key that does not exist is not an error (deleting twice is safe). */
    void delete(String key);

    boolean exists(String key);

    /** Can this store hand out temporary URLs that another service may use without our keys? */
    default boolean canPresign() {
        return false;
    }

    /** A URL that reads this one object until it expires. Never log it: whoever has it can use it. */
    default URI presignDownload(String key, Duration validFor) {
        throw new UnsupportedOperationException("This storage cannot presign");
    }

    /** A URL that writes this one object, with this content type, until it expires. */
    default URI presignUpload(String key, String contentType, Duration validFor) {
        throw new UnsupportedOperationException("This storage cannot presign");
    }
}
