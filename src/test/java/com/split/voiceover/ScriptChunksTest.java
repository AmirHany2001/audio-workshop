package com.split.voiceover;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ScriptChunksTest {

    @Test
    void aShortTextStaysWhole() {
        assertThat(ScriptChunks.split("أهلا بيك. إزيك؟", 100)).containsExactly("أهلا بيك. إزيك؟");
    }

    @Test
    void aLongTextIsCutAfterSentencesAndNothingIsLost() {
        String text = "جملة أولى هنا؟ جملة تانية هنا. ".repeat(50).strip();

        var pieces = ScriptChunks.split(text, 120);

        assertThat(pieces).allSatisfy(piece -> {
            assertThat(piece.length()).isLessThanOrEqualTo(120);
            assertThat(piece).matches("(?s).*[.؟]$");
        });
        assertThat(String.join(" ", pieces)).isEqualTo(text);
    }

    @Test
    void withoutPunctuationItCutsAtSpacesAndWithoutSpacesAnywhere() {
        assertThat(ScriptChunks.split("واحد اتنين تلاتة اربعة", 12)).allMatch(piece -> piece.length() <= 12);
        assertThat(String.join("", ScriptChunks.split("a".repeat(25), 10))).hasSize(25);
    }
}
