package com.split.storage;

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
}
