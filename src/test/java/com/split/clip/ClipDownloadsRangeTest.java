package com.split.clip;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ClipDownloadsRangeTest {

    private static ClipDownloads.Plan plan(String header) {
        return ClipDownloads.choose("t", "k", 1000, header);
    }

    @Test
    void noHeaderMeansTheWholeFile() {
        ClipDownloads.Plan p = plan(null);
        assertThat(p.partial()).isFalse();
        assertThat(p.start()).isZero();
        assertThat(p.length()).isEqualTo(1000);
    }

    @Test
    void oneRangeIsClippedToTheFile() {
        ClipDownloads.Plan p = plan("bytes=900-5000");
        assertThat(p.partial()).isTrue();
        assertThat(p.start()).isEqualTo(900);
        assertThat(p.length()).isEqualTo(100);
        assertThat(plan("bytes=-100").start()).isEqualTo(900);
        assertThat(plan("bytes=-5000").start()).isZero();   // a suffix longer than the file is the whole file
    }

    @Test
    void startPastTheEndIsNotSatisfiable() {
        assertThatThrownBy(() -> plan("bytes=1000-")).isInstanceOf(ClipDownloads.RangeNotSatisfiableException.class);
    }

    @Test
    void anEmptyFileIsAlwaysWhole() {
        assertThat(ClipDownloads.choose("t", "k", 0, "bytes=0-5").partial()).isFalse();
    }
}
