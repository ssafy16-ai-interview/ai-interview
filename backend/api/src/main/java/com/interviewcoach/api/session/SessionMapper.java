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
                      String policy, String baselineSession) {}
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
            JSON_UNQUOTE(JSON_EXTRACT(settings_snapshot, '$.comparison_baseline_session_id'))
        FROM sessions WHERE id = #{id} AND user_id = #{user} AND status NOT IN ('DELETING','DELETED')
        """)
    SessionRow findSession(@Param("id") String id, @Param("user") String user);

    @Select("""
        SELECT id, sequence_no, kind, question_snapshot, status, parent_round_id, retry_of_round_id
        FROM rounds WHERE session_id = #{session} AND user_id = #{user} ORDER BY sequence_no
        """)
    List<RoundRow> rounds(@Param("session") String session, @Param("user") String user);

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
