package com.split.clip;

import com.split.storage.StorageService;
import com.split.user.AccountDataEraser;
import org.springframework.stereotype.Component;

/** Deletes every audio object (source and result) of a user, including clips already marked DELETED. */
@Component
class ClipAccountEraser implements AccountDataEraser {

    private final ClipRepository clips;
    private final StorageService storage;

    ClipAccountEraser(ClipRepository clips, StorageService storage) {
        this.clips = clips;
        this.storage = storage;
    }

    @Override
    public void erase(long userId) {
        for (String key : clips.sourceKeysOf(userId)) {
            storage.delete(key);
        }
        for (String key : clips.outputKeysOf(userId)) {
            storage.delete(key);
        }
    }
}
