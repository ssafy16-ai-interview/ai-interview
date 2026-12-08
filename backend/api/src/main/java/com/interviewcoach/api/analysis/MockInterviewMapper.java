package com.interviewcoach.api.analysis;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface MockInterviewMapper {
    record RoundInput(int revision, String question, String category) {}
    record Outbox(String id, String jobId, String payload, int attempts) {}
    record Lease(int attempt, long token, String transcriptId) {}

    @Select("""
        SELECT input_revision, question_snapshot, question_category FROM rounds
        WHERE id=#{id} AND status='FINALIZING' FOR UPDATE
        """)
    RoundInput finalizing(String id);

    @Select("""
        SELECT COUNT(*) FROM transcript_revisions
        WHERE round_id=#{round} AND source='STT' AND status='FINAL' AND model_version<>'mock-local'
        """)
    int hasSttTranscript(String round);

    @Insert("INSERT INTO transcript_revisions (id, round_id, source, model_version) VALUES (#{id}, #{round}, 'STT', 'mock-local')")
    void openTranscript(@Param("id") String id, @Param("round") String round);

    @Insert("""
        INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text)
        SELECT #{id}, #{transcript}, 0, 0, duration_ms, #{text} FROM rounds WHERE id=#{round}
        """)
    void addSpan(@Param("id") String id, @Param("transcript") String transcript,
                 @Param("round") String round, @Param("text") String text);

    @Update("UPDATE transcript_revisions SET status='FINAL', finalized_at=UTC_TIMESTAMP(6) WHERE id=#{id}")
    void finalizeTranscript(String id);

    @Update("""
        UPDATE rounds SET status='ANALYZING',
          stage_status=JSON_SET(stage_status,'$.upload','SUCCEEDED','$.transcript','SUCCEEDED','$.language','QUEUED')
        WHERE id=#{id}
        """)
    void analyzing(String id);

    @Insert("""
        INSERT INTO analysis_jobs (id,round_id,stage,input_revision,deadline_at,payload_ref)
        VALUES (#{id},#{round},'LLM_EVALUATE',#{revision},UTC_TIMESTAMP(6)+INTERVAL 5 MINUTE,#{ref})
        """)
    void job(@Param("id") String id, @Param("round") String round, @Param("revision") int revision, @Param("ref") String ref);

    @Insert("""
        INSERT INTO outbox_events (id,job_id,aggregate_type,aggregate_id,event_type,routing_key,payload,available_at)
        VALUES (#{id},#{job},'ROUND',#{round},'MOCK_LLM_EVALUATE','interview.evaluate',#{message},UTC_TIMESTAMP(6))
        """)
    void enqueue(@Param("id") String id, @Param("job") String job, @Param("round") String round, @Param("message") String message);

    @Select("""
        SELECT id,job_id,payload,publish_attempts FROM outbox_events
        WHERE event_type='MOCK_LLM_EVALUATE' AND status='PENDING' AND available_at <= UTC_TIMESTAMP(6)
        ORDER BY available_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
        """)
    Outbox nextOutbox();

    @Update("""
        UPDATE outbox_events SET status='SENT', publish_attempts=publish_attempts+1,
            published_at=UTC_TIMESTAMP(6) WHERE id=#{id}
        """)
    void sent(String id);

    @Update("""
        UPDATE outbox_events SET status=#{status}, publish_attempts=publish_attempts+1,
          available_at=TIMESTAMPADD(SECOND,#{backoff},UTC_TIMESTAMP(6)) WHERE id=#{id}
        """)
    void defer(@Param("id") String id, @Param("status") String status, @Param("backoff") int backoff);

    @Update("""
        UPDATE rounds r JOIN analysis_jobs j ON j.round_id=r.id AND j.input_revision=r.input_revision
        SET r.status='FAILED', r.stage_status=JSON_SET(r.stage_status,'$.language','FAILED'),
            j.status='FAILED', j.finished_at=UTC_TIMESTAMP(6), j.error_code='MOCK_DISPATCH_FAILED', j.retryable=FALSE
        WHERE j.id=#{job} AND j.status='QUEUED' AND r.status='ANALYZING'
        """)
    void failUnstarted(String job);

    @Update("""
        UPDATE rounds r JOIN analysis_jobs j ON j.round_id=r.id AND j.input_revision=r.input_revision
        JOIN outbox_events o ON o.job_id=j.id AND o.event_type='MOCK_LLM_EVALUATE'
        SET r.status='FAILED', r.stage_status=JSON_SET(r.stage_status,'$.language','FAILED'),
            j.status='FAILED', j.finished_at=UTC_TIMESTAMP(6), j.error_code='MOCK_DEADLINE', j.retryable=FALSE,
            j.lease_owner=NULL,j.lease_expires_at=NULL
        WHERE j.status IN ('QUEUED','RUNNING') AND j.deadline_at <= UTC_TIMESTAMP(6) AND r.status='ANALYZING'
        """)
    void expire();

    @Update("""
        UPDATE analysis_jobs SET status='RUNNING', attempt=attempt+1, lease_token=lease_token+1,
            lease_owner='mock-local', lease_expires_at=deadline_at, heartbeat_at=UTC_TIMESTAMP(6),
            started_at=UTC_TIMESTAMP(6)
        WHERE id=#{job} AND round_id=#{round} AND input_revision=#{revision} AND stage='LLM_EVALUATE'
          AND status='QUEUED' AND deadline_at > UTC_TIMESTAMP(6)
        """)
    void claim(@Param("job") String job, @Param("round") String round, @Param("revision") int revision);

    @Select("""
        SELECT attempt,lease_token,JSON_UNQUOTE(payload_ref->'$.transcript_revision_id')
        FROM analysis_jobs WHERE id=#{job} AND round_id=#{round} AND input_revision=#{revision}
          AND status='RUNNING' AND lease_owner='mock-local' AND deadline_at > UTC_TIMESTAMP(6)
        """)
    Lease lease(@Param("job") String job, @Param("round") String round, @Param("revision") int revision);

    @Select("SELECT id FROM transcript_spans WHERE transcript_revision_id=#{transcript} ORDER BY sequence LIMIT 1")
    String span(String transcript);
}
