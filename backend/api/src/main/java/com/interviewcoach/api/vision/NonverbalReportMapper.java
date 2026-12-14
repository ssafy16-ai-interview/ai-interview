package com.interviewcoach.api.vision;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface NonverbalReportMapper {
    record Partial(String id, int version, int revision, String snapshot) {}
    record Card(String id, String category, String observation, String explanation, String suggestion, int priority,
                String metricKey) {}
    record Candidate(String id, String text, String rationale) {}
    record FirstEvent(String metricKey, int startMs, int endMs) {}

    @Select("""
        SELECT metric_key, start_ms, end_ms FROM (
            SELECT d.metric_key, e.start_ms, e.end_ms,
                   ROW_NUMBER() OVER (PARTITION BY d.id ORDER BY e.start_ms, e.end_ms, e.id) AS event_no
            FROM behavior_events e JOIN metric_definitions d ON d.id=e.metric_id
            WHERE e.round_id=#{round} AND e.observation_revision=#{revision} AND d.definition_version='nonverbal-v1'
        ) events WHERE event_no=1
        """)
    List<FirstEvent> firstEvents(@Param("round") String round, @Param("revision") int revision);

    /** 언어 부분 보고서가 나왔고(PARTIAL_READY) 비언어 관측도 끝난(OBSERVED) 라운드. */
    @Select("""
        SELECT id FROM rounds
        WHERE status='PARTIAL_READY' AND JSON_UNQUOTE(JSON_EXTRACT(stage_status,'$.nonverbal'))='OBSERVED'
        ORDER BY ended_at, id LIMIT 10
        """)
    List<String> pending();

    @Select("""
        SELECT p.id, p.version, p.input_revision, p.input_snapshot
        FROM rounds r JOIN reports p ON p.round_id=r.id AND p.input_revision=r.input_revision
        WHERE r.id=#{round} AND r.status='PARTIAL_READY'
          AND JSON_UNQUOTE(JSON_EXTRACT(r.stage_status,'$.nonverbal'))='OBSERVED'
          AND p.status='PARTIAL'
          AND p.version=(SELECT MAX(v.version) FROM reports v WHERE v.round_id=r.id)
        FOR UPDATE
        """)
    Partial lockPartial(String round);

    record Speechless(int revision, String language, String transcriptId) {}

    /**
     * 언어 결과 없이 끝난 라운드: 말이 없어 언어 평가를 건너뛰었거나(SKIPPED) 언어 평가가 실패했다(FAILED).
     * 비언어 관측이 끝났으면 비언어만으로 READY 판을 게시한다. 언어 실패로 라운드가 FAILED 여도 대상이다.
     */
    @Select("""
        SELECT id FROM rounds
        WHERE status IN ('FINALIZING','ANALYZING','FAILED')
          AND JSON_UNQUOTE(JSON_EXTRACT(stage_status,'$.nonverbal'))='OBSERVED'
          AND JSON_UNQUOTE(JSON_EXTRACT(stage_status,'$.language')) IN ('SKIPPED','FAILED')
          AND EXISTS (SELECT 1 FROM transcript_revisions t WHERE t.round_id=rounds.id AND t.status='FINAL')
          AND NOT EXISTS (SELECT 1 FROM reports p WHERE p.round_id=rounds.id AND p.input_revision=rounds.input_revision
                            AND p.status='READY')
        ORDER BY ended_at, id LIMIT 10
        """)
    List<String> pendingWithoutLanguage();

    /** READY 보고서는 확정 전사가 있어야 한다(ck_d1_13). 말이 없던 답변도 빈 확정 전사가 있다. */
    @Select("""
        SELECT r.input_revision, JSON_UNQUOTE(JSON_EXTRACT(r.stage_status,'$.language')),
               (SELECT t.id FROM transcript_revisions t WHERE t.round_id=r.id AND t.status='FINAL'
                 ORDER BY t.revision_no DESC LIMIT 1)
        FROM rounds r
        WHERE r.id=#{round} AND r.status IN ('FINALIZING','ANALYZING','FAILED')
          AND JSON_UNQUOTE(JSON_EXTRACT(r.stage_status,'$.nonverbal'))='OBSERVED'
          AND JSON_UNQUOTE(JSON_EXTRACT(r.stage_status,'$.language')) IN ('SKIPPED','FAILED')
          AND NOT EXISTS (SELECT 1 FROM reports p WHERE p.round_id=r.id AND p.input_revision=r.input_revision
                            AND p.status='READY')
        FOR UPDATE
        """)
    Speechless lockSpeechless(String round);

    @Insert("""
        INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status, summary, strengths,
                             limitations, input_snapshot, model_version, prompt_version, rubric_version, observation_revision)
        SELECT #{id}, #{round}, #{transcript},
               COALESCE((SELECT MAX(v.version) FROM reports v WHERE v.round_id=#{round}), 0) + 1,
               #{revision}, 'READY', #{summary}, JSON_ARRAY(),
               JSON_ARRAY(#{languageLimit}, 'VIDEO_EVIDENCE_UNAVAILABLE', 'NONVERBAL_CRITERIA_UNVALIDATED'),
               #{snapshot}, 'nonverbal-only', 'none', 'nonverbal-v1', #{revision}
        """)
    void insertNonverbalOnly(@Param("id") String id, @Param("round") String round, @Param("transcript") String transcript,
                             @Param("revision") int revision, @Param("summary") String summary,
                             @Param("languageLimit") String languageLimit, @Param("snapshot") String snapshot);

    @Select("""
        SELECT d.metric_key, COUNT(e.id), COALESCE(SUM(e.end_ms-e.start_ms),0), COALESCE(MIN(e.start_ms),0),
               COALESCE(q.valid_duration_ms,0), COALESCE(q.coverage_ratio,0)
        FROM metric_definitions d
        LEFT JOIN observation_quality q ON q.metric_id=d.id AND q.round_id=#{round} AND q.observation_revision=#{revision}
        LEFT JOIN behavior_events e ON e.metric_id=d.id AND e.round_id=#{round} AND e.observation_revision=#{revision}
        WHERE d.definition_version='nonverbal-v1'
        GROUP BY d.metric_key, q.valid_duration_ms, q.coverage_ratio
        ORDER BY d.metric_key
        """)
    List<NonverbalCards.Stat> stats(@Param("round") String round, @Param("revision") int revision);

    @Insert("""
        INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status, summary, strengths,
                             limitations, input_snapshot, model_version, prompt_version, rubric_version, observation_revision)
        SELECT #{id}, round_id, transcript_revision_id, version+1, input_revision, 'READY', summary, strengths,
               JSON_ARRAY('VIDEO_EVIDENCE_UNAVAILABLE','NONVERBAL_CRITERIA_UNVALIDATED'), #{snapshot},
               model_version, prompt_version, rubric_version, input_revision
        FROM reports WHERE id=#{from}
        """)
    void insertReady(@Param("id") String id, @Param("from") String from, @Param("snapshot") String snapshot);

    @Select("""
        SELECT f.id, f.category, f.observation, f.explanation, f.suggestion, f.priority, d.metric_key
        FROM feedback_items f LEFT JOIN metric_definitions d ON d.id=f.metric_id
        WHERE f.report_id=#{report} ORDER BY f.priority
        """)
    List<Card> cards(String report);

    @Insert("""
        INSERT INTO feedback_items (id, report_id, metric_id, category, observation, explanation, suggestion, priority)
        VALUES (#{id}, #{report},
                (SELECT d.id FROM metric_definitions d WHERE d.metric_key=#{metric} AND d.definition_version='nonverbal-v1'),
                #{category}, #{observation}, #{explanation}, #{suggestion}, #{priority})
        """)
    void insertCard(@Param("id") String id, @Param("report") String report, @Param("category") String category,
                    @Param("observation") String observation, @Param("explanation") String explanation,
                    @Param("suggestion") String suggestion, @Param("priority") int priority,
                    @Param("metric") String metricKey);

    @Select("SELECT id, text, rationale FROM followup_candidates WHERE report_id=#{report} AND status='AVAILABLE'")
    List<Candidate> candidates(String report);

    @Insert("""
        INSERT INTO followup_candidates (id, report_id, text, rationale) VALUES (#{id}, #{report}, #{text}, #{rationale})
        """)
    void insertCandidate(@Param("id") String id, @Param("report") String report,
                         @Param("text") String text, @Param("rationale") String rationale);

    @Insert("""
        INSERT INTO followup_sources (candidate_id, transcript_span_id)
        SELECT #{to}, transcript_span_id FROM followup_sources WHERE candidate_id=#{from}
        """)
    void copySources(@Param("from") String from, @Param("to") String to);

    @Update("""
        UPDATE rounds SET status='READY', stage_status=JSON_SET(stage_status,'$.nonverbal','SUCCEEDED')
        WHERE id=#{round}
        """)
    void markReady(String round);
}
