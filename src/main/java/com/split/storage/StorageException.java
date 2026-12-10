package com.split.storage;

/** The store failed or refused (network, permissions, bad range). Wraps SDK and I/O errors so callers never see them. */
public class StorageException extends RuntimeException {

    public StorageException(String message) {
        super(message);
    }

    public StorageException(String message, Throwable cause) {
        super(message, cause);
    }
}
