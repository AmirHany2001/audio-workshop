package com.split.editing;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class JobFailurePolicyTest {

    private final JobFailurePolicy policy = new JobFailurePolicy("PT30S,PT2M,PT10M", 2);

    @Test
    void permanentErrorsNeverRetry() {
        for (String code : new String[] {"EDIT_FAILED", "OUTPUT_INVALID", "OUTPUT_TOO_LARGE", "SOURCE_MISSING"}) {
            assertThat(policy.decide(code, 1, 3).retry()).as(code).isFalse();
        }
    }

    @Test
    void transientErrorsRetryWithGrowingDelays() {
        for (String code : new String[] {"EDIT_CRASHED", "STORAGE_ERROR", "JOB_ERROR", "ENGINE_NOT_INSTALLED"}) {
            assertThat(policy.decide(code, 1, 4)).as(code).isEqualTo(new JobFailurePolicy.Decision(true, Duration.ofSeconds(30)));
        }
        assertThat(policy.decide("JOB_ERROR", 2, 4).delay()).isEqualTo(Duration.ofMinutes(2));
        assertThat(policy.decide("JOB_ERROR", 3, 4).delay()).isEqualTo(Duration.ofMinutes(10));
    }

    @Test
    void theLastAttemptEndsInFailure() {
        assertThat(policy.decide("JOB_ERROR", 3, 3).retry()).isFalse();
        assertThat(policy.decide("JOB_ERROR", 2, 3).retry()).isTrue();
        assertThat(policy.decide("JOB_ERROR", 1, 1).retry()).as("a job allowed one attempt").isFalse();
    }

    @Test
    void aTimeoutIsRetriedOnceAtMost() {
        assertThat(policy.decide("EDIT_TIMEOUT", 1, 3).retry()).isTrue();
        assertThat(policy.decide("EDIT_TIMEOUT", 2, 3).retry()).as("second timeout: give up").isFalse();
    }

    @Test
    void aCodeNobodyClassifiedIsTreatedAsTransient() {
        assertThat(policy.decide("SOMETHING_NEW", 1, 3).retry()).isTrue();
    }

    @Test
    void whenThereAreMoreAttemptsThanDelaysTheLastDelayIsReused() {
        JobFailurePolicy short2 = new JobFailurePolicy("PT5S,PT20S", 2);

        assertThat(short2.decide("JOB_ERROR", 5, 9).delay()).isEqualTo(Duration.ofSeconds(20));
    }
}
