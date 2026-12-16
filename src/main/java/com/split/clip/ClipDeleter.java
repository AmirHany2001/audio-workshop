package com.split.clip;

import com.split.storage.StorageException;
import com.split.storage.StorageService;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Deletes a clip in three steps, so a crash between any two leaves something the sweep can finish and never leaves
 * a clip that looks alive without its files:
 * <ol>
 * <li>mark it DELETED and free its quota (one short transaction): from this moment it is hidden and costs nothing;</li>
 * <li>delete its files from storage (no transaction open);</li>
 * <li>delete the row. If step 2 failed the row stays DELETED, with its keys, for the orphan sweep.</li>
 * </ol>
 */
@Service
class ClipDeleter {

    private static final Logger log = LoggerFactory.getLogger(ClipDeleter.class);

    private final ClipWriter writer;   // its methods are the transactions (a call inside this class would skip the proxy)
    private final StorageService storage;

    ClipDeleter(ClipWriter writer, StorageService storage) {
        this.writer = writer;
        this.storage = storage;
    }

    void delete(Long userId, UUID id) {
        ClipWriter.Keys keys = writer.markDeleted(userId, id);
        try {
            if (keys.source() != null) {
                storage.delete(keys.source());
            }
            if (keys.output() != null) {
                storage.delete(keys.output());
            }
        } catch (StorageException e) {
            // The user's view is already "deleted" and the quota is free. The leftover row is the sweep's job (L30).
            log.error("Files of deleted clip {} could not be removed; the row is kept for the sweep", id, e);
            return;
        }
        writer.removeRow(id);
    }

}
