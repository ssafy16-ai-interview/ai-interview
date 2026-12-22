package com.interviewcoach.api.session;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface SessionMapper {
    record BankQuestion(String id, String text, String category, String rubric, int version) {}
    record Cached(String hash, String body) {}
    record SessionRow(String id, String status, String role, int seconds, int followupLimit, int retryLimit,
                      String policy, String baselineSession, String title, String memo,
                      String preparedType, String preparedRequirement, String preparedEvidence) {}
    record RoundRow(String id, int sequence, String kind, String question, String status, String parentId, String retryId) {}
    record OwnedRound(String sessionId, String kind, String status, String sessionStatus, boolean localCapture,
                      String mimeType, int revision, LocalDateTime startedAt, LocalDateTime endedAt) {}

    @Select("SELECT id FROM users WHERE id = #{user} AND status = 'ACTIVE' FOR UPDATE")
    String lockUser(@Param("user") String user);

    @Select("SELECT id, text, category, rubric, version FROM questions WHERE id = #{id} AND active = TRUE")
    BankQuestion findQuestion(@Param("id") String id);

    @Select("""
        SELECT request_hash, response_body FROM idempotency_keys
        WHERE user_id = #{user} AND request_scope = 'POST /api/v1/sessions' AND idempotency_key = #{key}
          AND expires_at > UTC_TIMESTAMP(6) AND status = 'COMPLETED'
        """)
    Cached findReceipt(@Param("user") String user, @Param("key") String key);

    @Delete("""
        DELETE FROM idempotency_keys WHERE user_id = #{user} AND request_scope = 'POST /api/v1/sessions'
          AND idempotency_key = #{key} AND expires_at <= UTC_TIMESTAMP(6)
        """)
    void deleteExpiredReceipt(@Param("user") String user, @Param("key") String key);

    @Insert("""
        INSERT INTO idempotency_keys (user_id, request_scope, idempotency_key, request_hash, status,
            response_status, response_body, created_at, expires_at)
        VALUES (#{user}, 'POST /api/v1/sessions', #{key}, #{hash}, 'COMPLETED', 201, #{body},
            UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) + INTERVAL 24 HOUR)
        """)
    void saveReceipt(@Param("user") String user, @Param("key") String key, @Param("hash") String hash,
                     @Param("body") String body);

    @Select("SELECT session_id FROM rounds WHERE user_id = #{user} AND uq_rounds_active_user_guard = 1 FOR UPDATE")
    String activeSession(@Param("user") String user);

    @Select("""
        SELECT id FROM sessions WHERE user_id = #{user} AND status = 'COMPLETED'
            AND expires_at > UTC_TIMESTAMP(6) AND deleted_at IS NULL
        ORDER BY ended_at DESC, created_at DESC, id DESC LIMIT 1
        """)
    String latestCompleted(@Param("user") String user);

    @Insert("""
        INSERT INTO sessions (id, user_id, job_role, answer_limit_sec, settings_snapshot, policy_version)
        VALUES (#{id}, #{user}, #{role}, #{seconds}, #{settings}, #{policy})
        """)
    void insertSession(@Param("id") String id, @Param("user") String user, @Param("role") String role,
                       @Param("seconds") int seconds, @Param("settings") String settings, @Param("policy") String policy);

    @Insert("""
        INSERT INTO rounds (id, session_id, user_id, question_id, sequence_no, kind, question_snapshot,
            question_category, rubric_snapshot, capture_config, stage_status)
        VALUES (#{id}, #{session}, #{user}, #{questionId}, 1, 'ROOT', #{question}, #{category}, #{rubric},
            JSON_OBJECT(), JSON_OBJECT())
        """)
    void insertRoot(@Param("id") String id, @Param("session") String session, @Param("user") String user,
                    @Param("questionId") String questionId, @Param("question") String question,
                    @Param("category") String category, @Param("rubric") String rubric);

    @Insert("""
        INSERT INTO session_baselines (session_id, baseline_id, baseline_snapshot)
        SELECT #{session}, b.id, JSON_OBJECT('metric_id', b.metric_id, 'baseline_value', b.baseline_value,
            'baseline_context', b.baseline_context, 'baseline_round_id', b.baseline_round_id,
            'baseline_report_id', b.baseline_report_id)
        FROM feedback_baselines b
        JOIN rounds r ON r.id = b.baseline_round_id AND r.user_id = b.user_id
        JOIN reports p ON p.id = b.baseline_report_id AND p.round_id = r.id AND p.status = 'READY'
        WHERE b.user_id = #{user} AND r.session_id = #{previous} AND b.status = 'ACTIVE'
        """)
    void freezeBaselines(@Param("session") String session, @Param("previous") String previous, @Param("user") String user);

    @Select("""
        SELECT id, status, job_role, answer_limit_sec, followup_limit, retry_limit, policy_version,
            JSON_UNQUOTE(JSON_EXTRACT(settings_snapshot, '$.comparison_baseline_session_id')),
            settings_snapshot->>'$.record_title', settings_snapshot->>'$.record_memo',
            settings_snapshot->>'$.prepared_question.type', settings_snapshot->>'$.prepared_question.requirement',
            settings_snapshot->>'$.prepared_question.evidence'
        FROM sessions WHERE id = #{id} AND user_id = #{user} AND status NOT IN ('DELETING','DELETED')
            AND deleted_at IS NULL AND expires_at > UTC_TIMESTAMP(6)
            AND EXISTS (SELECT 1 FROM users WHERE users.id = #{user} AND users.status = 'ACTIVE')
        """)
    SessionRow findSession(@Param("id") String id, @Param("user") String user);

    @Update("""
        UPDATE sessions SET settings_snapshot=JSON_SET(settings_snapshot, '$.record_title', #{title}, '$.record_memo', #{memo})
        WHERE id=#{id} AND user_id=#{user} AND deleted_at IS NULL AND status NOT IN ('DELETING','DELETED')
          AND expires_at > UTC_TIMESTAMP(6)
        """)
    int saveNotes(@Param("id") String id, @Param("user") String user, @Param("title") String title, @Param("memo") String memo);

    @Select("""
        SELECT id, sequence_no, kind, question_snapshot, status, parent_round_id, retry_of_round_id
        FROM rounds WHERE session_id = #{session} AND user_id = #{user} ORDER BY sequence_no
        """)
    List<RoundRow> rounds(@Param("session") String session, @Param("user") String user);

    record DurationComparison(String previousSessionId, LocalDateTime previousEndedAt, int previousMs, int currentMs) {}

    @Select("""
        SELECT previous.id, previous.ended_at, old_answer.duration_ms AS previous_ms, answer.duration_ms AS current_ms
        FROM sessions current_session
        JOIN rounds answer ON answer.session_id=current_session.id AND answer.kind='ROOT' AND answer.user_id=#{user}
        JOIN sessions previous ON previous.user_id=#{user} AND previous.id<>current_session.id
          AND previous.status='COMPLETED' AND previous.ended_at<=current_session.created_at
          AND previous.deleted_at IS NULL AND previous.expires_at>UTC_TIMESTAMP(6)
        JOIN rounds old_answer ON old_answer.session_id=previous.id AND old_answer.kind='ROOT' AND old_answer.user_id=#{user}
          AND BINARY old_answer.question_snapshot=BINARY answer.question_snapshot
          AND old_answer.question_category=answer.question_category
        WHERE current_session.id=#{session} AND current_session.user_id=#{user}
          AND old_answer.duration_ms IS NOT NULL AND answer.duration_ms IS NOT NULL
        ORDER BY previous.ended_at DESC, previous.id DESC LIMIT 1
        """)
    DurationComparison durationComparison(@Param("session") String session, @Param("user") String user);

    record HistoryRow(String id, String status, LocalDateTime createdAt, LocalDateTime endedAt,
                      int roundCount, int readyRoundCount, String title) {}

    @Select("""
        <script>
        SELECT s.id, s.status, s.created_at, s.ended_at,
            (SELECT COUNT(*) FROM rounds r WHERE r.session_id = s.id AND r.status != 'CANCELLED'),
            (SELECT COUNT(*) FROM rounds r WHERE r.session_id = s.id AND r.status = 'READY'),
            s.settings_snapshot->>'$.record_title'
        FROM sessions s JOIN users u ON u.id = s.user_id
        WHERE s.user_id = #{user} AND u.status = 'ACTIVE' AND s.deleted_at IS NULL
            AND s.status NOT IN ('DELETING','DELETED') AND s.expires_at > UTC_TIMESTAMP(6)
        <if test="status != null">AND s.status = #{status}</if>
        <if test="from != null">AND s.created_at &gt;= #{from}</if>
        <if test="to != null">AND s.created_at &lt; #{to}</if>
        <if test="afterTime != null">
            AND (s.created_at &lt; #{afterTime} OR (s.created_at = #{afterTime} AND s.id &lt; #{afterId}))
        </if>
        ORDER BY s.created_at DESC, s.id DESC LIMIT #{limit}
        </script>
        """)
    List<HistoryRow> history(@Param("user") String user, @Param("status") String status,
        @Param("from") LocalDateTime from, @Param("to") LocalDateTime to,
        @Param("afterTime") LocalDateTime afterTime, @Param("afterId") String afterId, @Param("limit") int limit);

    @Select("""
        SELECT r.session_id, r.kind, r.status AS round_status, s.status AS session_status,
            COALESCE(JSON_UNQUOTE(r.capture_config->'$.mode') = 'LOCAL_PREVIEW', FALSE) AS local_capture,
            JSON_UNQUOTE(r.capture_config->'$.video.mime_type') AS mime_type, r.input_revision, r.started_at, r.ended_at
        FROM rounds r
        JOIN sessions s ON s.id = r.session_id AND s.user_id = r.user_id
        WHERE r.id = #{id} AND r.user_id = #{user} AND s.deleted_at IS NULL
            AND s.status NOT IN ('DELETING','DELETED') FOR UPDATE
        """)
    OwnedRound lockOwnedRound(@Param("id") String id, @Param("user") String user);

    @Update("""
        UPDATE rounds SET status = 'RECORDING', started_at = UTC_TIMESTAMP(6),
            capture_config = JSON_OBJECT('mode', 'LOCAL_PREVIEW', 'video', JSON_OBJECT('mime_type', #{mimeType}))
        WHERE id = #{id} AND status = 'CREATED'
        """)
    void startRootCapture(@Param("id") String id, @Param("mimeType") String mimeType);

    /** 녹화 중인 라운드를 새 시도로 바꾼다: 입력 버전 +1, 시작 시각·단계 상태를 새로. */
    @Update("""
        UPDATE rounds SET input_revision = input_revision + 1, started_at = UTC_TIMESTAMP(6), stage_status = JSON_OBJECT(),
            capture_config = JSON_OBJECT('mode', 'LOCAL_PREVIEW', 'video', JSON_OBJECT('mime_type', #{mimeType}))
        WHERE id = #{id} AND status = 'RECORDING'
        """)
    void restartRootCapture(@Param("id") String id, @Param("mimeType") String mimeType);

    @Delete("""
        DELETE s FROM transcript_spans s JOIN transcript_revisions t ON t.id = s.transcript_revision_id
        WHERE t.round_id = #{id}
        """)
    void deleteTranscriptSpans(String id);

    @Delete("DELETE FROM transcript_revisions WHERE round_id = #{id}")
    void deleteTranscripts(String id);

    @Update("""
        UPDATE rounds SET status = 'FINALIZING', ended_at = GREATEST(started_at, UTC_TIMESTAMP(6))
        WHERE id = #{id} AND status = 'RECORDING'
        """)
    void endRootCapture(@Param("id") String id);

    @Update("""
        UPDATE rounds SET status = 'CANCELLED',
            ended_at = COALESCE(ended_at, GREATEST(started_at, UTC_TIMESTAMP(6)))
        WHERE id = #{id}
        """)
    int cancelRoot(@Param("id") String id);

    @Update("UPDATE sessions SET status = 'CANCELLED', ended_at = UTC_TIMESTAMP(6) WHERE id = #{id} AND status = 'ACTIVE'")
    int cancelSession(@Param("id") String id);
}
