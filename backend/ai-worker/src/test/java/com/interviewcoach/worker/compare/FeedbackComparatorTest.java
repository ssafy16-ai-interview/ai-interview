package com.interviewcoach.worker.compare;

import com.interviewcoach.worker.compare.FeedbackComparator.Reason;
import com.interviewcoach.worker.compare.FeedbackComparator.Result;
import com.interviewcoach.worker.compare.MetricDefinition.Direction;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FeedbackComparatorTest {

    // 손-얼굴 접근 분당 횟수: 낮을수록 좋음. 1분 이상 관측, 0.5회/분 이상 그리고 20% 이상 변해야 "변함" [테스트용 값]
    static final MetricDefinition HAND = new MetricDefinition("HAND_NEAR_FACE", "nonverbal-v1",
        Direction.LOWER_BETTER, 60_000, 0.5, 0.2, true);

    static MetricObservation obs(Double v, int ms) {
        return new MetricObservation("HAND_NEAR_FACE", "nonverbal-v1", v, ms);
    }

    @Test
    void lowerIsBetterImprovesWhenRateDrops() {
        var c = FeedbackComparator.compare(HAND, obs(3.0, 120_000), obs(1.0, 120_000));
        assertThat(c.result()).isEqualTo(Result.IMPROVED);
        assertThat(c.comparable()).isTrue();
        assertThat(c.delta()).isEqualTo(-2.0);
    }

    @Test
    void risingRateNeedsPracticeAndSmallChangeIsSimilar() {
        assertThat(FeedbackComparator.compare(HAND, obs(1.0, 120_000), obs(3.0, 120_000)).result())
            .isEqualTo(Result.NEEDS_PRACTICE);
        // 0.3회/분 변화는 최소 절대 변화(0.5) 미만
        assertThat(FeedbackComparator.compare(HAND, obs(2.0, 120_000), obs(2.3, 120_000)).result())
            .isEqualTo(Result.SIMILAR);
    }

    @Test
    void higherIsBetterUsesOppositeSign() {
        var smile = new MetricDefinition("SMILE", "nonverbal-v1", Direction.HIGHER_BETTER, 60_000, 0.05, 0.2, true);
        var c = FeedbackComparator.compare(smile, new MetricObservation("SMILE", "nonverbal-v1", 0.10, 90_000),
            new MetricObservation("SMILE", "nonverbal-v1", 0.25, 90_000));
        assertThat(c.result()).isEqualTo(Result.IMPROVED);
    }

    @Test
    void missingMeasurementIsNotZero() {
        var c = FeedbackComparator.compare(HAND, obs(3.0, 120_000), obs(null, 0));
        assertThat(c.result()).isEqualTo(Result.NOT_COMPARABLE);
        assertThat(c.comparable()).isFalse();
        assertThat(c.reasons()).containsExactly(Reason.MEASUREMENT_MISSING);
    }

    @Test
    void definitionChangeAndMissingBaselineAreNotCompared() {
        var older = new MetricObservation("HAND_NEAR_FACE", "nonverbal-v0", 3.0, 120_000);
        assertThat(FeedbackComparator.compare(HAND, older, obs(1.0, 120_000)).reasons())
            .containsExactly(Reason.DEFINITION_CHANGED);
        assertThat(FeedbackComparator.compare(HAND, null, obs(1.0, 120_000)).reasons())
            .containsExactly(Reason.BASELINE_MISSING);
    }

    @Test
    void shortObservationIsInsufficient() {
        var c = FeedbackComparator.compare(HAND, obs(3.0, 120_000), obs(0.0, 30_000));
        assertThat(c.result()).isEqualTo(Result.NOT_COMPARABLE);
        assertThat(c.reasons()).containsExactly(Reason.INSUFFICIENT_OBSERVATION);
    }

    @Test
    void unvalidatedCriteriaArePending() {
        var draft = new MetricDefinition("HAND_NEAR_FACE", "nonverbal-v1", Direction.LOWER_BETTER, null, null, null, false);
        var c = FeedbackComparator.compare(draft, obs(3.0, 120_000), obs(1.0, 120_000));
        assertThat(c.result()).isEqualTo(Result.PENDING_CRITERIA);
        assertThat(c.reasons()).containsExactly(Reason.CRITERIA_UNVALIDATED);
        assertThat(c.value()).isEqualTo(1.0);
    }

    @Test
    void changedRulesAreNotComparedEvenWithTheSameDefinition() {
        var c = FeedbackComparator.rulesChanged(obs(1.0, 120_000));
        assertThat(c.comparable()).isFalse();
        assertThat(c.result()).isEqualTo(Result.NOT_COMPARABLE);
        assertThat(c.reasons()).containsExactly(Reason.DEFINITION_CHANGED);
        assertThat(c.delta()).isNull();
        assertThat(c.value()).isEqualTo(1.0);
    }

    @Test
    void zeroBaselineUsesAbsoluteThresholdOnly() {
        assertThat(FeedbackComparator.compare(HAND, obs(0.0, 120_000), obs(1.0, 120_000)).result())
            .isEqualTo(Result.NEEDS_PRACTICE);
    }
}
