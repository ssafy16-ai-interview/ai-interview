package com.interviewcoach.api.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.interviewcoach.api.vision.NonverbalEvidence;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

/** DB 없이 보고서 조립만 본다. 근거 발화는 snapshot 의 검증된 id 중 이 라운드 전사에 있는 구간만, 시간순으로 붙는다. */
class ReportVerbalEvidenceTest {
    private static final String ROUND = "8a6e0f9c-4c3c-4f43-9d55-6f0c2d6c1a01";
    private static final String OWNER = "owner";

    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void attachesSnapshotSpansThatBelongToTheRoundTranscriptOrderedByTime() {
        var store = new FakeStore("""
            {"verbal_source_span_ids":{"card-1":["late","early","late","foreign"],"card-2":[]},
             "observation_revision":1}
            """, "[\"VIDEO_EVIDENCE_UNAVAILABLE\",\"NONVERBAL_CRITERIA_UNVALIDATED\"]");
        var report = new ReportController(store, json, mock(NonverbalEvidence.class))
            .report(jwt(), ROUND, null).getBody().data();

        assertThat(store.askedRound).isEqualTo(ROUND);
        assertThat(store.askedTranscript).isEqualTo("transcript-1");
        var first = report.items().get(0);
        assertThat((List<Object>) first.evidence()).containsExactly(
            new ReportController.TranscriptEvidence("TRANSCRIPT", "early", 1_000, 2_000, "먼저 로그를 봤습니다."),
            new ReportController.TranscriptEvidence("TRANSCRIPT", "late", 5_000, 6_500, "0.3초로 줄었습니다."));
        assertThat(report.items().get(1).evidence()).isEmpty();
        // 비언어 카드는 그대로 감지 장면만 쓴다(영상이 없으면 빈 목록).
        assertThat(report.items().get(2).category()).isEqualTo("NONVERBAL");
        assertThat(report.items().get(2).evidence()).isEmpty();
        // 근거 발화가 있어도 영상 근거 제한 표시는 남는다.
        assertThat(report.limitations().toString()).contains("VIDEO_EVIDENCE_UNAVAILABLE");
    }

    @Test
    void oldReportsWithoutSourcesStillServeEmptyEvidence() {
        var store = new FakeStore("{}", "[]");
        var report = new ReportController(store, json, mock(NonverbalEvidence.class))
            .report(jwt(), ROUND, null).getBody().data();
        assertThat(report.items()).allSatisfy(card -> assertThat(card.evidence()).isEmpty());
        assertThat(store.askedTranscript).isNull();
    }

    private static Jwt jwt() {
        return Jwt.withTokenValue("token").header("alg", "none").subject(OWNER).build();
    }

    private static final class FakeStore implements ReportMapper {
        private final String snapshot;
        private final String limitations;
        String askedRound;
        String askedTranscript;

        FakeStore(String snapshot, String limitations) {
            this.snapshot = snapshot;
            this.limitations = limitations;
        }

        @Override public Status status(String id, String owner) {
            return OWNER.equals(owner) && ROUND.equals(id)
                ? new Status(id, "READY", 1, "{}", 0, "report-1", false, null) : null;
        }

        @Override public Report report(String round, int revision, Integer version) {
            return new Report("report-1", 2, 1, "READY", "요약", "[]", limitations, "m", "p", "r", 1,
                "transcript-1", snapshot);
        }

        @Override public List<Card> cards(String report) {
            return List.of(new Card("card-1", "VERBAL", "관찰", "설명", "제안", null),
                new Card("card-2", "VERBAL", "관찰 2", "설명 2", "제안 2", null),
                new Card("card-3", "NONVERBAL", "고개", "설명 3", "제안 3", "HEAD_DOWN"));
        }

        @Override public List<MetricComparison> comparisons(String report) { return List.of(); }
        @Override public Transcript reportTranscript(String round, String report) { return null; }
        @Override public Transcript transcript(String round, int revision) { return null; }
        @Override public PreviousAnswer previousAnswer(String round, String owner) { return null; }
        @Override public List<Span> spans(String transcript) { return List.of(); }

        @Override public List<Span> evidenceSpans(String round, String transcript) {
            askedRound = round;
            askedTranscript = transcript;
            return List.of(new Span("late", 2, 5_000, 6_500, "0.3초로 줄었습니다."),
                new Span("uncited", 1, 3_000, 4_000, "인용하지 않은 구간"),
                new Span("early", 0, 1_000, 2_000, "먼저 로그를 봤습니다."));
        }
    }
}
