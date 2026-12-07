package com.interviewcoach.api.session;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface SessionFlowMapper {
    record Session(String id, String status, int followupLimit, int retryLimit) {}
    record Parent(String id, String sessionId, int sequence, String status, String question, String category, String rubric) {}
    record Candidate(String id, String reportId, String question, String status, String model) {}
    record Counts(int sequence, int followups, int retries) {}

    @Select("""
        SELECT id,status,followup_limit,retry_limit FROM sessions WHERE id=#{id} AND user_id=#{user}
            AND deleted_at IS NULL AND status NOT IN ('DELETING','DELETED') AND expires_at > UTC_TIMESTAMP(6)
        """)
    Session session(@Param("id") String id, @Param("user") String user);

    @Select("""
        SELECT id,session_id,sequence_no,status,question_snapshot,question_category,rubric_snapshot
        FROM rounds WHERE id=#{id} AND user_id=#{user}
        """)
    Parent parent(@Param("id") String id, @Param("user") String user);

    @Select("""
        SELECT c.id,p.id,c.text,p.status,p.model_version
        FROM rounds r JOIN reports p ON p.round_id=r.id AND p.input_revision=r.input_revision
        JOIN followup_candidates c ON c.report_id=p.id
        WHERE r.id=#{round} AND p.version=(SELECT MAX(v.version) FROM reports v
                WHERE v.round_id=r.id AND v.input_revision=r.input_revision)
            AND c.status='AVAILABLE' AND EXISTS (SELECT 1 FROM followup_sources f WHERE f.candidate_id=c.id)
            AND NOT EXISTS (SELECT 1 FROM rounds prior WHERE prior.session_id=r.session_id
                AND LOWER(TRIM(prior.question_snapshot))=LOWER(TRIM(c.text)))
        ORDER BY c.created_at,c.id LIMIT 1
        """)
    Candidate candidate(String round);

    @Select("""
        SELECT COALESCE(MAX(sequence_no),0),COALESCE(SUM(kind='FOLLOWUP'),0),COALESCE(SUM(kind='RETRY'),0)
        FROM rounds WHERE session_id=#{session}
        """)
    Counts counts(String session);

    @Insert("""
        INSERT INTO rounds(id,session_id,user_id,sequence_no,kind,question_snapshot,question_category,rubric_snapshot,
                           parent_round_id,retry_of_round_id,candidate_id,capture_config,stage_status)
        VALUES (#{round},#{session},#{user},#{sequence},#{kind},#{question},#{category},#{rubric},
                #{parent},#{retry},#{candidate},JSON_OBJECT(),JSON_OBJECT())
        """)
    void addRound(@Param("round") String round, @Param("session") String session, @Param("user") String user,
        @Param("sequence") int sequence, @Param("kind") String kind, @Param("question") String question,
        @Param("category") String category, @Param("rubric") String rubric, @Param("parent") String parent,
        @Param("retry") String retry, @Param("candidate") String candidate);

    @Update("UPDATE followup_candidates SET status='USED' WHERE id=#{id} AND status='AVAILABLE'")
    int useCandidate(String id);

    @Update("""
        UPDATE sessions SET status='COMPLETED',ended_at=UTC_TIMESTAMP(6)
        WHERE id=#{session} AND status='ACTIVE'
        """)
    int complete(String session);

    @Select("""
        SELECT request_hash,response_body FROM idempotency_keys
        WHERE user_id=#{user} AND request_scope=#{scope} AND idempotency_key=#{key}
          AND expires_at > UTC_TIMESTAMP(6) AND status='COMPLETED'
        """)
    SessionMapper.Cached receipt(@Param("user") String user, @Param("scope") String scope, @Param("key") String key);

    @Delete("""
        DELETE FROM idempotency_keys WHERE user_id=#{user} AND request_scope=#{scope}
            AND idempotency_key=#{key} AND expires_at <= UTC_TIMESTAMP(6)
        """)
    void deleteExpired(@Param("user") String user, @Param("scope") String scope, @Param("key") String key);

    @Insert("""
        INSERT INTO idempotency_keys(user_id,request_scope,idempotency_key,request_hash,status,response_status,
                                     response_body,created_at,expires_at)
        VALUES (#{user},#{scope},#{key},#{hash},'COMPLETED',201,#{body},UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 24 HOUR)
        """)
    void save(@Param("user") String user, @Param("scope") String scope, @Param("key") String key,
              @Param("hash") String hash, @Param("body") String body);
}
