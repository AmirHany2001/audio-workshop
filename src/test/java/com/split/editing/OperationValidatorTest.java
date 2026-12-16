package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.platform.ApiException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperationValidatorTest {

    private final OperationValidator validator = new OperationValidator(10, 1000);

    private void rejects(List<Operation> ops, Integer length, EditingErrorCode code) {
        assertThatThrownBy(() -> validator.validate(ops, length)).isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).getErrorCode()).isEqualTo(code);
    }

    @Test
    void noOperationsKeepsTheWholeClip() {
        assertThat(validator.validate(List.of(), 10_000)).isEqualTo(10_000);
    }

    @Test
    void aGoodTrimReturnsTheResultLength() {
        assertThat(validator.validate(List.of(new Trim(2000, 5000)), 10_000)).isEqualTo(3000);
    }

    @Test
    void theEdgesAreInclusiveWhereTheyShouldBe() {
        assertThat(validator.validate(List.of(new Trim(0, 10_000)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(new Trim(0, 1000)), 10_000)).as("exactly the minimum").isEqualTo(1000);
        assertThat(validator.validate(List.of(new Trim(9000, 10_000)), 10_000)).isEqualTo(1000);
    }

    @Test
    void badRangesAreRejected() {
        rejects(List.of(new Trim(-1, 5000)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
        rejects(List.of(new Trim(5000, 5000)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
        rejects(List.of(new Trim(6000, 5000)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
        rejects(List.of(new Trim(0, 10_001)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
        rejects(List.of(new Trim(0, Long.MAX_VALUE)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
        rejects(List.of(new Trim(Long.MIN_VALUE, 5000)), 10_000, EditingErrorCode.EDIT_INVALID_RANGE);
    }

    @Test
    void aTrimOnAClipWithNoKnownLengthIsRejected() {
        rejects(List.of(new Trim(0, 2000)), null, EditingErrorCode.EDIT_INVALID_RANGE);
    }

    @Test
    void aResultUnderTheMinimumIsRejected() {
        rejects(List.of(new Trim(0, 999)), 10_000, EditingErrorCode.EDIT_TOO_SHORT);
        rejects(List.of(), 999, EditingErrorCode.EDIT_TOO_SHORT);
    }

    @Test
    void twoTrimsAreRejected() {
        rejects(List.of(new Trim(0, 2000), new Trim(3000, 5000)), 10_000, EditingErrorCode.EDIT_DUPLICATE_OPERATION);
    }

    @Test
    void tooManyOperationsAreRejectedBeforeAnythingElse() {
        List<Operation> many = new ArrayList<>();
        for (int i = 0; i < 11; i++) {
            many.add(new Trim(0, 2000));
        }
        rejects(many, 10_000, EditingErrorCode.EDIT_TOO_MANY_OPERATIONS);
    }
}
