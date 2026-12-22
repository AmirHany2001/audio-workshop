package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.platform.ApiException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class OperationValidatorTest {

    private final OperationValidator validator = new OperationValidator(14, 1000, 600_000);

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
        for (int i = 0; i < 15; i++) {
            many.add(new Trim(0, 2000));
        }
        rejects(many, 10_000, EditingErrorCode.EDIT_TOO_MANY_OPERATIONS);
    }

    // ---- speed, fade, volume, normalize ----------------------------------------------------------------------------

    @Test
    void speedChangesTheResultLength() {
        assertThat(validator.validate(List.of(new Speed(2.0)), 10_000)).isEqualTo(5000);
        assertThat(validator.validate(List.of(new Speed(0.5)), 10_000)).isEqualTo(20_000);
        assertThat(validator.validate(List.of(new Trim(0, 6000), new Speed(1.5)), 10_000)).isEqualTo(4000);
    }

    @Test
    void speedOutsideTheRangeOrNotANumberIsRefused() {
        for (double bad : new double[] {0.49, 2.01, 0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> validator.validate(List.of(new Speed(bad)), 10_000)).as("speed " + bad)
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_INVALID_SPEED));
        }
        assertThat(validator.validate(List.of(new Speed(0.5)), 10_000)).isPositive();
        assertThat(validator.validate(List.of(new Speed(2.0)), 10_000)).isPositive();
    }

    @Test
    void theMinimumLengthIsCheckedAfterTheSpeedChange() {
        assertThatThrownBy(() -> validator.validate(List.of(new Speed(2.0)), 1500)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_TOO_SHORT));
    }

    @Test
    void fadesMustBePositiveAndFitInsideTheResult() {
        assertThat(validator.validate(List.of(new Fade(1000, 2000)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(new Fade(0, 500)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(new Fade(5000, 5000)), 10_000)).as("exactly the whole clip").isEqualTo(10_000);
        for (Fade bad : new Fade[] {new Fade(0, 0), new Fade(-1, 500), new Fade(500, -1), new Fade(6000, 5000)}) {
            assertThatThrownBy(() -> validator.validate(List.of(bad), 10_000)).as(bad.toString())
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_INVALID_FADE));
        }
    }

    @Test
    void fadesAreMeasuredAgainstTheResultAfterTrimAndSpeed() {
        // 10 s, trimmed to 4 s, doubled speed: 2 s result. A 1.5 s + 1.5 s fade no longer fits.
        List<Operation> ops = List.of(new Trim(0, 4000), new Speed(2.0), new Fade(1500, 1500));

        assertThatThrownBy(() -> validator.validate(ops, 10_000)).isInstanceOfSatisfying(ApiException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_INVALID_FADE));
        assertThat(validator.validate(List.of(new Trim(0, 4000), new Speed(2.0), new Fade(1000, 1000)), 10_000))
                .isEqualTo(2000);
    }

    @Test
    void volumeMustBeInsideTheRange() {
        assertThat(validator.validate(List.of(new Volume(-40)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(new Volume(20)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(new Volume(0)), 10_000)).isEqualTo(10_000);
        for (double bad : new double[] {-40.1, 20.1, Double.NaN, Double.NEGATIVE_INFINITY}) {
            assertThatThrownBy(() -> validator.validate(List.of(new Volume(bad)), 10_000)).as("db " + bad)
                    .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_INVALID_VOLUME));
        }
    }

    @Test
    void everyKindCanBeUsedOnceTogetherInAnyOrderButNotTwice() {
        List<Operation> all = List.of(new Normalize(), new Volume(3), new Fade(500, 500), new Speed(1.25), new Trim(0, 8000));

        assertThat(validator.validate(all, 10_000)).isEqualTo(6400);
        for (List<Operation> twice : List.<List<Operation>>of(List.of(new Speed(1), new Speed(1.2)), List.of(new Fade(1, 1), new Fade(2, 2)),
                List.of(new Volume(1), new Volume(2)), List.of(new Normalize(), new Normalize()))) {
            assertThatThrownBy(() -> validator.validate(twice, 10_000)).isInstanceOfSatisfying(ApiException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_DUPLICATE_OPERATION));
        }
    }
}
