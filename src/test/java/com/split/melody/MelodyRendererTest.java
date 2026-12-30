package com.split.melody;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class MelodyRendererTest {

    private static Choices with(Choices.Style style, Choices.Instrument instrument) {
        return new Choices(Choices.Mood.JOYFUL, Choices.Speed.MEDIUM, style, instrument, Choices.Maqam.BAYATI);
    }

    @Test
    void degreesFollowTheMaqamWithItsQuarterTones() {
        assertThat(Choices.Maqam.RAST.pitch(1)).isEqualTo(60);
        assertThat(Choices.Maqam.RAST.pitch(3)).isEqualTo(63.5);
        assertThat(Choices.Maqam.RAST.pitch(8)).isEqualTo(72);
        assertThat(Choices.Maqam.RAST.pitch(0)).isEqualTo(58.5);
        assertThat(Choices.Maqam.HIJAZ.pitch(3)).isEqualTo(66);
    }

    @Test
    void everyStyleAndInstrumentMakesSoundOfTheExpectedLength() {
        List<List<Score.Note>> lines = List.of(List.of(new Score.Note(1, 1), new Score.Note(5, 4)));
        for (Choices.Style style : List.of(Choices.Style.EASTERN, Choices.Style.WESTERN, Choices.Style.CHURCH)) {
            for (Choices.Instrument instrument : List.of(Choices.Instrument.NAY, Choices.Instrument.OUD,
                    Choices.Instrument.PIANO, Choices.Instrument.ORGAN)) {
                byte[] pcm = MelodyRenderer.render(new Score(with(style, instrument), lines));

                // a bar before, two bars for five beats, a bar after, two beats to ring out
                assertThat(pcm).hasSize((int) (18 * 0.625 * MelodyRenderer.RATE) * 2);
                int loudest = 0;
                for (int i = 0; i < pcm.length; i += 2) {
                    loudest = Math.max(loudest, Math.abs((short) ((pcm[i] & 0xff) | pcm[i + 1] << 8)));
                }
                assertThat(loudest).isBetween(28_000, 29_000);
            }
        }
    }

    @Test
    void everyLineLeavesABeatToBreathe() {
        List<Score.Note> full = List.of(new Score.Note(1, 4));
        List<Score.Note> short3 = List.of(new Score.Note(1, 3));

        assertThat(Score.barsOf(full)).isEqualTo(2);
        assertThat(Score.barsOf(short3)).isEqualTo(1);
        var timeline = new Score(with(Choices.Style.CHURCH, Choices.Instrument.ORGAN), List.of(short3, full))
                .timeline();
        assertThat(timeline.get(0).getFirst().startMs()).isEqualTo(2500);
        assertThat(timeline.get(1).getFirst().startMs()).isEqualTo(5000);
    }

    @Test
    void aScoreOutOfBoundsIsRefused() {
        Choices choices = with(Choices.Style.CHURCH, Choices.Instrument.ORGAN);
        for (Score.Note bad : List.of(new Score.Note(40, 1), new Score.Note(1, 0), new Score.Note(1, Double.NaN))) {
            assertThatThrownBy(() -> new Score(choices, List.of(List.of(bad))))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new Score(choices, List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
