package com.split.storage;

/** There is no object under the key. */
public class StorageNotFoundException extends StorageException {

    public StorageNotFoundException(String key) {
        super("No object under key " + key);
    }
}
