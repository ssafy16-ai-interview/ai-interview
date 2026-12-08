package com.interviewcoach.api.analysis;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 실제 조각 STT 전사로 만든 LLM_EVALUATE 작업. Mock 의 MOCK_LLM_EVALUATE 와 outbox 종류로 나뉜다. */
@Mapper
interface EvaluationQueueMapper {
    record Ready(int revision, String question, String category, String transcriptId) {}
    record Outbox(String id, String jobId, String payload, int attempts) {}

    /** 영상 저장이 끝났고(FINALIZING + 원본 READY), 말이 든 FINAL STT 전사가 있고, 작업이 아직 없을 때만. */
    @Select("""
        SELECT r.input_revision, r.question_snapshot, r.question_category,
          (SELECT t.id FROM transcript_revisions t
           WHERE t.round_id=r.id AND t.status='FINAL' AND t.source='STT' AND t.model_version<>'mock-local'
             AND EXISTS (SELECT 1 FROM transcript_spans s WHERE s.transcript_revision_id=t.id)
           ORDER BY t.revision_no DESC LIMIT 1)
        FROM rounds r
        WHERE r.id=#{round} AND r.status='FINALIZING'
          AND EXISTS (SELECT 1 FROM media_assets m WHERE m.round_id=r.id AND m.kind='ORIGINAL_VIDEO' AND m.status='READY')
          AND NOT EXISTS (SELECT 1 FROM analysis_jobs j WHERE j.round_id=r.id AND j.stage='LLM_EVALUATE'
                          AND j.input_revision=r.input_revision)
        FOR UPDATE
        """)
    Ready ready(String round);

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
        VALUES (#{id},#{job},'ROUND',#{round},'LLM_EVALUATE','interview.evaluate',#{message},UTC_TIMESTAMP(6))
        """)
    void enqueue(@Param("id") String id, @Param("job") String job, @Param("round") String round, @Param("message") String message);

    @Select("""
        SELECT id,job_id,payload,publish_attempts FROM outbox_events
        WHERE event_type='LLM_EVALUATE' AND status='PENDING' AND available_at <= UTC_TIMESTAMP(6)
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
            j.status='FAILED', j.finished_at=UTC_TIMESTAMP(6), j.error_code='DISPATCH_FAILED', j.retryable=FALSE
        WHERE j.id=#{job} AND j.status='QUEUED' AND r.status='ANALYZING'
        """)
    void failUnstarted(String job);

    /** 기한(5분) 안에 결과가 없으면 실패로 닫는다. worker 가 죽어도 라운드가 ANALYZING 에 머물지 않게. */
    @Update("""
        UPDATE rounds r JOIN analysis_jobs j ON j.round_id=r.id AND j.input_revision=r.input_revision
        JOIN outbox_events o ON o.job_id=j.id AND o.event_type='LLM_EVALUATE'
        SET r.status='FAILED', r.stage_status=JSON_SET(r.stage_status,'$.language','FAILED'),
            j.status='FAILED', j.finished_at=UTC_TIMESTAMP(6), j.error_code='DEADLINE_EXCEEDED', j.retryable=FALSE,
            j.lease_owner=NULL,j.lease_expires_at=NULL
        WHERE j.status IN ('QUEUED','RUNNING') AND j.deadline_at <= UTC_TIMESTAMP(6) AND r.status='ANALYZING'
        """)
    void expire();
}
