package com.interviewcoach.worker.feedback;

import com.interviewcoach.common.speech.SpeechMetrics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class SpeechMetricsTest {

    @Test
    void countsSyllablesFillersAndLongSilences() {
        List<TranscriptSpan> spans = List.of(
            new TranscriptSpan("s1", 0, 30_000, "음 저는 프로젝트를"),      // 음절 8, 군말 1
            new TranscriptSpan("s2", 34_000, 64_000, "어 그 프로젝트에서 맡았습니다")); // 음절 13, 4초 침묵, 군말 1
        SpeechMetrics m = SpeechMetrics.of(spans);
        assertThat(m.speakingMs()).isEqualTo(60_000);
        assertThat(m.fillerCount()).isEqualTo(2);
        assertThat(m.fillersPerMin()).isEqualTo(2.0);
        assertThat(m.syllablesPerMin()).isEqualTo(21.0); // 21음절 ÷ 1분
        assertThat(m.longSilences()).hasSize(1);
        assertThat(m.longSilences().get(0)).containsExactly(30_000, 34_000);
    }

    @Test
    void ordinaryWordsAreNotFillers() {
        // "그 프로젝트", "저는"의 그·저는 군말로 세지 않는다
        SpeechMetrics m = SpeechMetrics.of(List.of(new TranscriptSpan("s1", 0, 1000, "그 프로젝트 저는")));
        assertThat(m.fillerCount()).isZero();
    }

    @Test
    void noSpeechIsUnobservedNotZero() {
        SpeechMetrics m = SpeechMetrics.of(List.of());
        assertThat(m.syllablesPerMin()).isNull();
        assertThat(m.fillersPerMin()).isNull();
    }

    /** 코드 리뷰 12-06: 순서가 뒤섞이거나 겹친 구간 */
    @Test
    void unsortedAndOverlappingSpansAreHandled() {
        var unsorted = SpeechMetrics.of(List.of(new TranscriptSpan("s2", 34_000, 64_000, "둘"),
            new TranscriptSpan("s1", 0, 30_000, "하나")));
        assertThat(unsorted.longSilences()).hasSize(1);
        assertThat(unsorted.longSilences().get(0)).containsExactly(30_000, 34_000);

        var nested = SpeechMetrics.of(List.of(new TranscriptSpan("a", 0, 10_000, "가"),
            new TranscriptSpan("b", 1_000, 2_000, "나"), new TranscriptSpan("c", 6_000, 7_000, "다")));
        assertThat(nested.longSilences()).isEmpty(); // a 가 말하는 중이다
        assertThat(nested.speakingMs()).isEqualTo(10_000);

        var dup = SpeechMetrics.of(List.of(new TranscriptSpan("a", 0, 60_000, "가"),
            new TranscriptSpan("b", 0, 60_000, "나")));
        assertThat(dup.speakingMs()).isEqualTo(60_000);
    }
}
