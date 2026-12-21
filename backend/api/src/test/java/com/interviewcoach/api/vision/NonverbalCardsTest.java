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
            assertThat(card.observation()).contains("3번").contains("모두 4.0초").contains("0분 42초");
            assertThat(card.metricKey()).isEqualTo("HAND_NEAR_FACE");
        });
    }

    @Test
    void recordedSceneIsTheFirstEventOfTheCardsMetric() {
        var mapper = mock(NonverbalReportMapper.class);
        when(mapper.firstEvents("round", 2)).thenReturn(List.of(
            new NonverbalReportMapper.FirstEvent("HAND_NEAR_FACE", 42_500, 43_200)));

        var scenes = new NonverbalEvidence(mapper).scenesByMetric("round", 2);
        assertThat(scenes).containsExactlyEntriesOf(java.util.Map.of(
            "HAND_NEAR_FACE", new NonverbalEvidence.Scene("BEHAVIOR", 42_500, 43_200)));
    }

    @Test
    void cardsStoredBeforeMetricIdsStillFindTheirMetric() {
        // 12-11 문구로 저장된 카드는 metric_id 가 없다. 문장 앞부분으로 지표를 찾아 장면을 계속 붙인다.
        assertThat(NonverbalEvidence.metricOf(null, "답변 중 얼굴 쪽으로 손이 간 순간이 3번 있었어요(처음 0분 42초)."))
            .isEqualTo("HAND_NEAR_FACE");
        assertThat(NonverbalEvidence.metricOf(null, "답변 중 고개를 좌우로 흔든 순간이 2번 있었어요(처음 1분 3초)."))
            .isEqualTo("HEAD_DIRECTION_CHANGE");
        assertThat(NonverbalEvidence.metricOf(null, "웃는 표정이 나온 시간이 25%였어요.")).isEqualTo("SMILE");
        assertThat(NonverbalEvidence.metricOf(null, "얼굴이나 손이 화면에 충분히 보이지 않아 일부 동작은 판단하지 않았어요.")).isNull();
        // 새 문장도 같은 규칙으로 찾힌다
        for (var card : NonverbalCards.from(List.of(stat("BODY_SWAY", 2, 3_000, 0), stat("SMILE", 1, 2_000, 0)))) {
            assertThat(NonverbalEvidence.metricOf(null, card.observation())).isEqualTo(card.metricKey());
        }
    }

    @Test
    void glassesTouchOnlyWhenFrequent() {
        // 2분 관측에 1번 → 5분 환산 2.5번이라 지적하지 않는다, 2번 → 5번이라 지적한다
        assertThat(NonverbalCards.from(List.of(stat("GLASSES_TOUCH", 1, 800, 10_000)))).isEmpty();
        assertThat(NonverbalCards.from(List.of(stat("GLASSES_TOUCH", 2, 1_600, 10_000)))).hasSize(1);
    }

    @Test
    void smileIsReportedAsTimeOnlyAndBrowDownIsNeverACard() {
        var cards = NonverbalCards.from(List.of(stat("SMILE", 4, 30_000, 5_000), stat("BROW_DOWN", 9, 60_000, 0)));

        assertThat(cards).singleElement().satisfies(card -> assertThat(card.observation()).contains("30.0초").contains("25%"));
        assertThat(NonverbalCards.from(List.of(stat("SMILE", 0, 0, 0)))).singleElement()
            .satisfies(card -> assertThat(card.observation()).contains("0%"));
    }

    @Test
    void cardsNeverJudgeTheBehavior() {
        // 기획서 피드백 원칙: 행동을 부정적으로 단정하지 않고 횟수·시간만 알린다
        var cards = NonverbalCards.from(List.of(stat("HAND_NEAR_FACE", 3, 4_000, 0), stat("GLASSES_TOUCH", 5, 3_000, 0),
            stat("GAZE_AWAY", 2, 5_000, 0), stat("BODY_SWAY", 4, 9_000, 0), stat("SMILE", 0, 0, 0)));

        assertThat(cards).hasSize(5).allSatisfy(card -> assertThat(card.observation() + card.explanation() + card.suggestion())
            .doesNotContain("산만", "딱딱", "차갑", "자신 없", "긴장", "보일 수 있", "인상"));
    }

    @Test
    void poorlyObservedMetricIsNotJudgedButReported() {
        var hidden = new NonverbalCards.Stat("HAND_NEAR_FACE", 5, 6_000, 1_000, 30_000, 0.2);

        assertThat(NonverbalCards.from(List.of(hidden))).singleElement()
            .satisfies(card -> assertThat(card.category()).isEqualTo("QUALITY"));
    }

    @Test
    void nothingObservedGivesNoCards() {
        assertThat(NonverbalCards.from(List.of(stat("HEAD_TURN", 0, 0, 0), stat("HAIR_TOUCH", 0, 0, 0)))).isEmpty();
    }
}
