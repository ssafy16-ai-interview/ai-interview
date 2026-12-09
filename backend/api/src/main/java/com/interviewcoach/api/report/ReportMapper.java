package com.interviewcoach.api.report;

import com.interviewcoach.common.speech.SpeechMetrics;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
interface ReportMapper {
    record Status(String id, String status, int revision, String stages, long elapsed,
                  String reportId, boolean languageRetryable, String originalMediaId) {}
    record Report(String id, int version, int revision, String status, String summary, String strengths,
                  String limitations, String model, String prompt, String rubric) {}
    record Card(String id, String category, String observation, String explanation, String suggestion) {}
    record Span(String span_id, int sequence, int start_ms, int end_ms, String text) implements SpeechMetrics.Span {
        @Override public int startMs() { return start_ms; }
        @Override public int endMs() { return end_ms; }
    }
    record Transcript(String id, int revision) {}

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
               model_version, prompt_version, rubric_version
        FROM reports WHERE round_id = #{round}
          AND ((#{version,jdbcType=INTEGER} IS NULL AND input_revision = #{revision}) OR version = #{version,jdbcType=INTEGER})
        ORDER BY version DESC LIMIT 1
        """)
    Report report(@Param("round") String round, @Param("revision") int revision, @Param("version") Integer version);

    @Select("""
        SELECT id, category, observation, explanation, suggestion FROM feedback_items
        WHERE report_id = #{report} ORDER BY priority, id
        """)
    List<Card> cards(String report);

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
        SELECT id, sequence, start_ms, end_ms, text FROM transcript_spans
        WHERE transcript_revision_id = #{transcript} ORDER BY sequence
        """)
    List<Span> spans(String transcript);
}
