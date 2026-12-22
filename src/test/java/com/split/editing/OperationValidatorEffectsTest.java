package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.split.platform.ApiException;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The rules for pitch, reverse, loop, eq and echo. */
class OperationValidatorEffectsTest {

    private final OperationValidator validator = new OperationValidator(13, 1000, 600_000);

    private void rejects(Operation op, Integer length, EditingErrorCode code) {
        assertThatThrownBy(() -> validator.validate(List.of(op), length)).as(op.toString())
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private static Eq eq(double... gains) {
        return new Eq(java.util.Arrays.stream(gains).boxed().toList());
    }

    @Test
    void pitchTakesWholeSemitonesFromMinusTwelveToTwelveButNotZero() {
        for (int ok : new int[] {-12, -1, 1, 12}) {
            assertThat(validator.validate(List.of(new Pitch(ok)), 10_000)).as("pitch " + ok).isEqualTo(10_000);
        }
        for (int bad : new int[] {-13, 0, 13, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            rejects(new Pitch(bad), 10_000, EditingErrorCode.EDIT_INVALID_PITCH);
        }
    }

    @Test
    void loopMultipliesTheLengthAndTakesTwoToTenRepeats() {
        assertThat(validator.validate(List.of(new Loop(3)), 10_000)).isEqualTo(30_000);
        assertThat(validator.validate(List.of(new Loop(2)), 10_000)).isEqualTo(20_000);
        assertThat(validator.validate(List.of(new Loop(10)), 10_000)).isEqualTo(100_000);
        for (int bad : new int[] {-1, 0, 1, 11, Integer.MAX_VALUE}) {
            rejects(new Loop(bad), 10_000, EditingErrorCode.EDIT_INVALID_LOOP);
        }
    }

    @Test
    void loopIsMeasuredAfterTrimAndSpeedAndBeforeTheMinimumLength() {
        // 10 s, trim 2 s, double speed: 1 s, looped 4 times: 4 s.
        assertThat(validator.validate(List.of(new Trim(0, 2000), new Speed(2.0), new Loop(4)), 10_000)).isEqualTo(4000);
        // a 0.5 s clip looped twice makes exactly one second, which is allowed
        assertThat(validator.validate(List.of(new Trim(0, 1000), new Speed(2.0), new Loop(2)), 10_000)).isEqualTo(1000);
    }

    @Test
    void reverseAndLoopHaveALengthLimitAndTheLimitIsInclusive() {
        assertThat(validator.validate(List.of(new Reverse()), 600_000)).isEqualTo(600_000);
        rejects(new Reverse(), 600_001, EditingErrorCode.EDIT_TOO_LONG_FOR_EFFECT);
        assertThat(validator.validate(List.of(new Loop(2)), 300_000)).isEqualTo(600_000);
        rejects(new Loop(2), 300_001, EditingErrorCode.EDIT_TOO_LONG_FOR_EFFECT);
        // a long clip is fine when neither of them is used
        assertThat(validator.validate(List.of(new Volume(3)), 900_000)).isEqualTo(900_000);
    }

    @Test
    void anEqNeedsTenGainsInRangeAndAtLeastOneThatIsNotZero() {
        assertThat(validator.validate(List.of(eq(0, 0, 0, 0, 0, 0, 0, 0, 0, 3)), 10_000)).isEqualTo(10_000);
        assertThat(validator.validate(List.of(eq(-12, -12, -12, -12, -12, 12, 12, 12, 12, 12)), 10_000)).isEqualTo(10_000);
        rejects(eq(0, 0, 0, 0, 0, 0, 0, 0, 0, 0), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(eq(1, 2, 3), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(eq(0, 0, 0, 0, 0, 0, 0, 0, 0, 12.01), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(eq(0, 0, 0, 0, 0, 0, 0, 0, 0, -12.01), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(eq(0, 0, 0, 0, 0, 0, 0, 0, 0, Double.NaN), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(new Eq(null), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(new Eq(java.util.Arrays.asList(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, null)), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
        rejects(new Eq(Collections.nCopies(11, 1.0)), 10_000, EditingErrorCode.EDIT_INVALID_EQ);
    }

    @Test
    void anEchoNeedsADelayFrom50To1000MsAndADecayFromTenthToNinetenths() {
        assertThat(validator.validate(List.of(new Echo(50, 0.1)), 10_000)).as("length plus the echo tail").isEqualTo(10_050);
        assertThat(validator.validate(List.of(new Echo(1000, 0.9)), 10_000)).isEqualTo(11_000);
        rejects(new Echo(49, 0.5), 10_000, EditingErrorCode.EDIT_INVALID_ECHO);
        rejects(new Echo(1001, 0.5), 10_000, EditingErrorCode.EDIT_INVALID_ECHO);
        rejects(new Echo(300, 0.09), 10_000, EditingErrorCode.EDIT_INVALID_ECHO);
        rejects(new Echo(300, 0.91), 10_000, EditingErrorCode.EDIT_INVALID_ECHO);
        rejects(new Echo(300, Double.NaN), 10_000, EditingErrorCode.EDIT_INVALID_ECHO);
    }

    @Test
    void theNewKindsCountForTheDuplicateRuleAndTheCountLimit() {
        assertThatThrownBy(() -> validator.validate(List.of(new Pitch(2), new Pitch(3)), 10_000))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getErrorCode()).isEqualTo(EditingErrorCode.EDIT_DUPLICATE_OPERATION));
        // all ten kinds together are allowed by the default limit of ten operations
        List<Operation> all = List.of(new Trim(0, 8000), new Speed(1.0), new Pitch(2), new Reverse(), new Loop(2),
                eq(1, 0, 0, 0, 0, 0, 0, 0, 0, 0), new Echo(200, 0.4), new Fade(500, 500), new Volume(1), new Normalize());
        assertThat(validator.validate(all, 10_000)).isEqualTo(16_200);   // 8 s x 2 + the 200 ms echo tail
    }

    @Test
    void aReadyMadeEffectNeedsItsStrength() {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> validator.validate(java.util.List.of(new Chorus(null)), 10_000))
                .hasMessageContaining("EDIT_INVALID_STRENGTH");
        org.assertj.core.api.Assertions.assertThat(validator.validate(java.util.List.of(
                new NoiseGate(Strength.LIGHT), new Compressor(Strength.MEDIUM), new Chorus(Strength.STRONG)), 10_000))
                .isEqualTo(10_000);
    }
}
