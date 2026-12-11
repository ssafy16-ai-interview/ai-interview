package com.interviewcoach.api.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import org.junit.jupiter.api.Test;

class NonverbalCardsTest {
    private static NonverbalCards.Stat stat(String key, int events, int eventMs, int firstMs) {
        return new NonverbalCards.Stat(key, events, eventMs, firstMs, 120_000, 0.95);
    }

    @Test
    void habitCardSaysHowOftenAndWhenFirst() {
        var cards = NonverbalCards.from(List.of(stat("HAND_NEAR_FACE", 3, 4_000, 42_500)));

        assertThat(cards).singleElement().satisfies(card -> {
            assertThat(card.category()).isEqualTo("NONVERBAL");
            assertThat(card.observation()).contains("3번").contains("0분 42초");
        });
    }

    @Test
    void recordedSceneUsesTheFirstMatchingEventAndOmitsSummaryOnlyCards() {
        var mapper = mock(NonverbalReportMapper.class);
        var stats = List.of(stat("HAND_NEAR_FACE", 3, 4_000, 42_500), stat("SMILE", 0, 0, 0));
        when(mapper.stats("round", 2)).thenReturn(stats);
        when(mapper.firstEvents("round", 2)).thenReturn(List.of(
            new NonverbalReportMapper.FirstEvent("HAND_NEAR_FACE", 42_500, 43_200)));

        var scenes = new NonverbalEvidence(mapper).scenesByObservation("round", 2);
        assertThat(scenes).containsExactlyEntriesOf(java.util.Map.of(
            NonverbalCards.from(stats).getFirst().observation(), new NonverbalEvidence.Scene("BEHAVIOR", 42_500, 43_200)));
    }

    @Test
    void glassesTouchOnlyWhenFrequent() {
        // 2분 관측에 1번 → 5분 환산 2.5번이라 지적하지 않는다, 2번 → 5번이라 지적한다
        assertThat(NonverbalCards.from(List.of(stat("GLASSES_TOUCH", 1, 800, 10_000)))).isEmpty();
        assertThat(NonverbalCards.from(List.of(stat("GLASSES_TOUCH", 2, 1_600, 10_000)))).hasSize(1);
    }

    @Test
    void smileIsStrengthWhenFrequentAndBrowDownIsNeverACard() {
        var cards = NonverbalCards.from(List.of(stat("SMILE", 4, 30_000, 5_000), stat("BROW_DOWN", 9, 60_000, 0)));

        assertThat(cards).singleElement().satisfies(card -> assertThat(card.observation()).contains("25%"));
    }

    @Test
    void poorlyObservedMetricIsNotJudgedButReported() {
        var hidden = new NonverbalCards.Stat("HAND_NEAR_FACE", 5, 6_000, 1_000, 30_000, 0.2);

        assertThat(NonverbalCards.from(List.of(hidden))).singleElement()
            .satisfies(card -> assertThat(card.category()).isEqualTo("QUALITY"));
    }

    @Test
    void nothingObservedGivesNoCards() {
        assertThat(NonverbalCards.from(List.of(stat("HEAD_TURN", 0, 0, 0), stat("SMILE", 1, 9_000, 0)))).isEmpty();
    }
}
