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
     * @param sourceDurationMs how long the clip is now (null only when the clip has no length yet)
     * @return the length the result will have, in ms (the source length when nothing is cut)
     * @throws ApiException a 422 that names the rule that failed
     */
    public long validate(List<Operation> ops, Integer sourceDurationMs) {
        if (ops.size() > maxOperations) {
            throw new ApiException(EditingErrorCode.EDIT_TOO_MANY_OPERATIONS);
        }
        long trims = ops.stream().filter(Trim.class::isInstance).count();
        if (trims > 1) {
            throw new ApiException(EditingErrorCode.EDIT_DUPLICATE_OPERATION);
        }
        long length = sourceDurationMs == null ? -1 : sourceDurationMs;
        for (Operation op : ops) {
            if (op instanceof Trim trim) {
                if (length < 0 || trim.startMs() < 0 || trim.startMs() >= trim.endMs() || trim.endMs() > length) {
                    throw new ApiException(EditingErrorCode.EDIT_INVALID_RANGE);
                }
                length = trim.endMs() - trim.startMs();
            }
        }
        if (length >= 0 && length < minResultMs) {
            throw new ApiException(EditingErrorCode.EDIT_TOO_SHORT);
        }
        return length;
    }
}
