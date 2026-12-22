package com.interviewcoach.api.report;

import com.interviewcoach.common.speech.SpeechMetrics;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
interface ReportMapper {
    record Status(String id, String status, int revision, String stages, long elapsed,
                  String reportId, boolean languageRetryable, String originalMediaId) {}
    record Report(String id, int version, int revision, String status, String summary, String strengths,
                  String limitations, String model, String prompt, String rubric, Integer observationRevision,
                  String transcriptId, String snapshot) {}
    record Card(String id, String category, String observation, String explanation, String suggestion, String metricKey) {}
    record Span(String span_id, int sequence, int start_ms, int end_ms, String text) implements SpeechMetrics.Span {
        @Override public int startMs() { return start_ms; }
        @Override public int endMs() { return end_ms; }
    }
    record Transcript(String id, int revision) {}
    /** definition_changed: 지표 정의나 비언어 판정 규칙이 달라 비교하지 않았다(reason_codes 의 DEFINITION_CHANGED, C-44). */
    record MetricComparison(String metric_key, String label, String unit, java.math.BigDecimal value,
                            java.math.BigDecimal baseline_value, String result, boolean definition_changed) {}
    /**
     * 보고서에 남은 지표 줄(report_metrics, COMPARE-01). eventCount 는 횟수 지표(COUNT_PER_MIN)의 분자, 다른 단위는 null.
     * coverage 는 비언어 지표의 관측 비율(observation_quality.coverage_ratio), 말하기 지표는 null.
     */
    record Metric(String metricKey, String label, String unit, String status, java.math.BigDecimal value,
                  java.math.BigDecimal eventCount, int validMs, java.math.BigDecimal coverage) {}
    record PreviousAnswer(String sessionId, int sequence, LocalDateTime endedAt, String transcriptId,
                          String rubricVersion, String snapshot) {}

    @Select("""
        SELECT r.id, r.status, r.input_revision, r.stage_status,
            GREATEST(0, COALESCE(TIMESTAMPDIFF(MICROSECOND, r.ended_at, UTC_TIMESTAMP(6)) DIV 1000, 0)),
            (SELECT p.id FROM reports p WHERE p.round_id = r.id AND p.input_revision = r.input_revision
                ORDER BY p.version DESC LIMIT 1),
            COALESCE(j.status = 'FAILED' AND j.retryable, FALSE),
            (SELECT m.id FROM media_assets m WHERE m.round_id=r.id AND m.kind='ORIGINAL_VIDEO'
              AND m.status='READY' AND m.deleted_at IS NULL AND m.expires_at > UTC_TIMESTAMP(6) LIMIT 1)
        FROM rounds r JOIN sessions s ON s.id = r.session_id JOIN users u ON u.id = r.user_id
        LEFT JOIN analysis_jobs j ON j.round_id = r.id AND j.input_revision = r.input_revision AND j.stage = 'LLM_EVALUATE'
        WHERE r.id = #{id} AND r.user_id = #{owner} AND u.status = 'ACTIVE' AND s.deleted_at IS NULL
            AND s.status NOT IN ('DELETING','DELETED') AND s.expires_at > UTC_TIMESTAMP(6)
        """)
    Status status(@Param("id") String id, @Param("owner") String owner);

    @Select("""
        SELECT id, version, input_revision, status, summary, strengths, limitations,
               model_version, prompt_version, rubric_version, observation_revision,
               transcript_revision_id, input_snapshot
        FROM reports WHERE round_id = #{round}
          AND ((#{version,jdbcType=INTEGER} IS NULL AND input_revision = #{revision}) OR version = #{version,jdbcType=INTEGER})
        ORDER BY version DESC LIMIT 1
        """)
    Report report(@Param("round") String round, @Param("revision") int revision, @Param("version") Integer version);

    @Select("""
        SELECT f.id, f.category, f.observation, f.explanation, f.suggestion, d.metric_key
        FROM feedback_items f LEFT JOIN metric_definitions d ON d.id = f.metric_id
        WHERE f.report_id = #{report} ORDER BY f.priority, f.id
        """)
    List<Card> cards(String report);

    /** COMPARE-01: ai-worker 가 READY 뒤에 남긴 직전 답변 대비 지표 비교. 아직 없으면 빈 목록이다. */
    @Select("""
        SELECT d.metric_key, d.label, d.unit, c.value, b.baseline_value, c.result,
               COALESCE(JSON_CONTAINS(c.reason_codes, '"DEFINITION_CHANGED"'), 0) = 1 AS definition_changed
        FROM feedback_comparisons c JOIN feedback_baselines b ON b.id = c.baseline_id
        JOIN metric_definitions d ON d.id = c.metric_id
        WHERE c.report_id = #{report} ORDER BY d.definition_version, d.metric_key
        """)
    List<MetricComparison> comparisons(String report);

    /** 이번 보고서의 지표 값. ai-worker 가 READY 뒤에 붙이므로 아직 없으면 빈 목록이다. */
    @Select("""
        SELECT d.metric_key, d.label, d.unit, m.measurement_status, m.value,
               CASE WHEN d.unit = 'COUNT_PER_MIN' THEN m.numerator END, m.valid_duration_ms, q.coverage_ratio
        FROM report_metrics m JOIN metric_definitions d ON d.id = m.metric_id
        LEFT JOIN observation_quality q ON q.id = m.observation_quality_id
        WHERE m.report_id = #{report} ORDER BY d.metric_key
        """)
    List<Metric> metrics(String report);

    @Select("""
        SELECT t.id, t.revision_no
        FROM reports p JOIN transcript_revisions t ON t.id = p.transcript_revision_id
        WHERE p.id = #{report} AND p.round_id = #{round} AND t.status = 'FINAL'
        """)
    Transcript reportTranscript(@Param("round") String round, @Param("report") String report);

    @Select("""
        SELECT id, revision_no FROM transcript_revisions
        WHERE round_id = #{round} AND revision_no = #{revision} AND status = 'FINAL'
        """)
    Transcript transcript(@Param("round") String round, @Param("revision") int revision);

    @Select("""
        SELECT previous.id AS session_id, old_answer.sequence_no, previous.ended_at, t.id AS transcript_id,
               p.rubric_version, p.input_snapshot
        FROM rounds answer JOIN sessions current_session ON current_session.id=answer.session_id
        JOIN sessions previous ON previous.user_id=current_session.user_id
          AND previous.status='COMPLETED' AND previous.ended_at<=current_session.created_at
          AND previous.id<>current_session.id AND previous.deleted_at IS NULL
          AND previous.expires_at>UTC_TIMESTAMP(6)
        JOIN rounds old_answer ON old_answer.session_id=previous.id AND old_answer.user_id=previous.user_id
          AND old_answer.kind='ROOT' AND BINARY old_answer.question_snapshot=BINARY answer.question_snapshot
          AND old_answer.question_category=answer.question_category
        JOIN reports p ON p.id=(SELECT candidate.id FROM reports candidate
            WHERE candidate.round_id=old_answer.id AND candidate.input_revision=old_answer.input_revision
            ORDER BY candidate.version DESC LIMIT 1)
        JOIN transcript_revisions t ON t.id=p.transcript_revision_id AND t.status='FINAL'
        WHERE answer.id=#{round} AND answer.user_id=#{owner} AND current_session.user_id=#{owner}
          AND answer.kind='ROOT' AND p.model_version<>'mock-local'
        ORDER BY previous.ended_at DESC, previous.id DESC, old_answer.sequence_no DESC LIMIT 1
        """)
    PreviousAnswer previousAnswer(@Param("round") String round, @Param("owner") String owner);

    @Select("""
        SELECT id, sequence, start_ms, end_ms, text FROM transcript_spans
        WHERE transcript_revision_id = #{transcript} ORDER BY sequence
        """)
    List<Span> spans(String transcript);

    /**
     * 언어 카드 근거로 쓸 수 있는 발화: 이 라운드의 확정 전사에 속한 구간만 시간순으로 돌려준다.
     * 카드가 어느 구간을 인용했는지는 보고서 input_snapshot 의 verbal_source_span_ids(저장 때 검증한 id)에서 고른다.
     */
    @Select("""
        SELECT s.id, s.sequence, s.start_ms, s.end_ms, s.text
        FROM transcript_spans s JOIN transcript_revisions t ON t.id = s.transcript_revision_id
        WHERE t.id = #{transcript} AND t.round_id = #{round} AND t.status = 'FINAL'
        ORDER BY s.start_ms, s.sequence
        """)
    List<Span> evidenceSpans(@Param("round") String round, @Param("transcript") String transcript);
}
