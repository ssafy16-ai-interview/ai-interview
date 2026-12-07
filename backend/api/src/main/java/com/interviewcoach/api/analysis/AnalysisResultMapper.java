package com.interviewcoach.api.analysis;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface AnalysisResultMapper {
    record Owner(String userId, String sessionId) {}
    record RoundInput(int revision, String status) {}
    record Job(int revision, int attempt, long leaseToken, String status, String transcriptId) {}
    record Report(String id, String roundId, String transcriptId, int version, int revision,
                  String summary, String strengths, String snapshot, String model,
                  String promptVersion, String rubricVersion) {}

    @Select("SELECT user_id, session_id FROM rounds WHERE id = #{roundId}")
    Owner owner(String roundId);

    @Select("SELECT id FROM users WHERE id = #{id} AND status = 'ACTIVE' FOR UPDATE")
    String lockUser(String id);

    @Select("""
        SELECT id FROM sessions
        WHERE id = #{id} AND status = 'ACTIVE' AND deleted_at IS NULL
          AND expires_at > UTC_TIMESTAMP(6) FOR UPDATE
        """)
    String lockSession(String id);

    @Select("SELECT input_revision, status FROM rounds WHERE id = #{id} FOR UPDATE")
    RoundInput lockRound(String id);

    @Select("""
        SELECT input_revision, attempt, lease_token, status,
            JSON_UNQUOTE(payload_ref->'$.transcript_revision_id')
        FROM analysis_jobs WHERE id = #{jobId} AND round_id = #{roundId}
          AND stage = 'LLM_EVALUATE' FOR UPDATE
        """)
    Job lockJob(@Param("jobId") String jobId, @Param("roundId") String roundId);

    @Select("SELECT payload_hash FROM processed_events WHERE event_id = #{eventId}")
    String processedHash(String eventId);

    @Insert("""
        INSERT INTO processed_events (event_id, job_id, round_id, consumer_name, payload_hash,
                                      received_attempt, received_lease_token, outcome)
        VALUES (#{eventId}, #{jobId}, #{roundId}, 'api-llm-result', #{hash}, #{attempt}, #{lease}, #{outcome})
        """)
    void recordEvent(@Param("eventId") String eventId, @Param("jobId") String jobId,
                     @Param("roundId") String roundId, @Param("hash") String hash,
                     @Param("attempt") int attempt, @Param("lease") long lease, @Param("outcome") String outcome);

    @Select("""
        SELECT id FROM transcript_revisions WHERE id = #{id} AND round_id = #{roundId} AND status = 'FINAL'
        """)
    String finalTranscript(@Param("id") String id, @Param("roundId") String roundId);

    @Select("SELECT id FROM transcript_spans WHERE transcript_revision_id = #{transcriptId}")
    List<String> spanIds(String transcriptId);

    @Select("SELECT COALESCE(MAX(version), 0) + 1 FROM reports WHERE round_id = #{roundId}")
    int nextReportVersion(String roundId);

    @Insert("""
        INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status,
                             summary, strengths, limitations, input_snapshot, model_version,
                             prompt_version, rubric_version, observation_revision)
        VALUES (#{id}, #{roundId}, #{transcriptId}, #{version}, #{revision}, 'PARTIAL', #{summary},
                #{strengths}, JSON_ARRAY('NONVERBAL_PENDING', 'VIDEO_EVIDENCE_UNAVAILABLE'),
                #{snapshot}, #{model}, #{promptVersion}, #{rubricVersion}, NULL)
        """)
    void insertReport(Report report);

    @Insert("""
        INSERT INTO feedback_items (id, report_id, category, observation, explanation, suggestion, priority)
        VALUES (#{id}, #{report}, 'VERBAL', #{observation}, #{explanation}, #{suggestion}, #{priority})
        """)
    void insertCard(@Param("id") String id, @Param("report") String report,
                    @Param("observation") String observation, @Param("explanation") String explanation,
                    @Param("suggestion") String suggestion, @Param("priority") int priority);

    @Insert("""
        INSERT INTO followup_candidates (id, report_id, text, rationale)
        VALUES (#{id}, #{report}, #{text}, #{rationale})
        """)
    void insertCandidate(@Param("id") String id, @Param("report") String report,
                         @Param("text") String text, @Param("rationale") String rationale);

    @Insert("INSERT INTO followup_sources (candidate_id, transcript_span_id) VALUES (#{id}, #{span})")
    void insertCandidateSource(@Param("id") String id, @Param("span") String span);

    @Update("""
        UPDATE analysis_jobs SET status = 'SUCCEEDED', result_ref = JSON_OBJECT('report_id', #{report}),
            error_code = NULL, retryable = FALSE, finished_at = UTC_TIMESTAMP(6),
            lease_owner = NULL, lease_expires_at = NULL
        WHERE id = #{job}
        """)
    void succeed(@Param("job") String job, @Param("report") String report);

    @Update("""
        UPDATE analysis_jobs SET status = 'FAILED', error_code = #{code}, retryable = #{retryable},
            finished_at = UTC_TIMESTAMP(6), lease_owner = NULL, lease_expires_at = NULL
        WHERE id = #{job}
        """)
    void fail(@Param("job") String job, @Param("code") String code, @Param("retryable") boolean retryable);

    @Update("""
        UPDATE rounds SET status = 'PARTIAL_READY',
            stage_status = JSON_SET(stage_status, '$.language', 'SUCCEEDED')
        WHERE id = #{round}
        """)
    void markPartial(String round);

    @Update("""
        UPDATE rounds SET stage_status = JSON_SET(stage_status, '$.language', 'FAILED') WHERE id = #{round}
        """)
    void markLanguageFailed(String round);
}
