package com.split.editing;

import com.split.platform.ApiException;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** The rules for a list of operations, checked before anything is queued. Pure: no database, no clock. */
@Component
public class OperationValidator {

    private final int maxOperations;
    private final long minResultMs;

    OperationValidator(@Value("${app.edits.max-operations:10}") int maxOperations,
            @Value("${app.edits.min-result-ms:1000}") long minResultMs) {
        this.maxOperations = maxOperations;
        this.minResultMs = minResultMs;
    }

    /**
     * Checks every operation and each kind at most once. The operations are looked at in the fixed order (trim, speed,
     * fade, volume, normalize), whatever order the request had, because that is the order FFmpeg applies them in.
     *
     * @param sourceDurationMs how long the clip is now (null only when the clip has no length yet)
     * @return the length the result will have, in ms (the source length when nothing changes it)
     * @throws ApiException a 422 that names the rule that failed
     */
    public long validate(List<Operation> ops, Integer sourceDurationMs) {
        if (ops.size() > maxOperations) {
            throw new ApiException(EditingErrorCode.EDIT_TOO_MANY_OPERATIONS);
        }
        if (ops.stream().map(Object::getClass).distinct().count() != ops.size()) {
            throw new ApiException(EditingErrorCode.EDIT_DUPLICATE_OPERATION);
        }
        long length = sourceDurationMs == null ? -1 : sourceDurationMs;

        Trim trim = find(ops, Trim.class);
        if (trim != null) {
            if (length < 0 || trim.startMs() < 0 || trim.startMs() >= trim.endMs() || trim.endMs() > length) {
                throw new ApiException(EditingErrorCode.EDIT_INVALID_RANGE);
            }
            length = trim.endMs() - trim.startMs();
        }
        Speed speed = find(ops, Speed.class);
        if (speed != null) {
            double f = speed.factor();
            if (!Double.isFinite(f) || f < Speed.MIN || f > Speed.MAX) {
                throw new ApiException(EditingErrorCode.EDIT_INVALID_SPEED);
            }
            if (length >= 0) {
                length = Math.round(length / f);
            }
        }
        if (length >= 0 && length < minResultMs) {
            throw new ApiException(EditingErrorCode.EDIT_TOO_SHORT);
        }
        Fade fade = find(ops, Fade.class);
        if (fade != null) {
            boolean bad = fade.inMs() < 0 || fade.outMs() < 0 || (fade.inMs() == 0 && fade.outMs() == 0)
                    || (length >= 0 && fade.inMs() + fade.outMs() > length);
            if (bad) {
                throw new ApiException(EditingErrorCode.EDIT_INVALID_FADE);
            }
        }
        Volume volume = find(ops, Volume.class);
        if (volume != null && (!Double.isFinite(volume.db()) || volume.db() < Volume.MIN_DB || volume.db() > Volume.MAX_DB)) {
            throw new ApiException(EditingErrorCode.EDIT_INVALID_VOLUME);
        }
        return length;
    }

    private static <T extends Operation> T find(List<Operation> ops, Class<T> type) {
        return ops.stream().filter(type::isInstance).map(type::cast).findFirst().orElse(null);
    }
}
