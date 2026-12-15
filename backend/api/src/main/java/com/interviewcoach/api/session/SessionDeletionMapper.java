package com.interviewcoach.api.session;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface SessionDeletionMapper {
    record Job(String id, String status, String progress) {}

    @Select("""
        SELECT id FROM sessions WHERE id=#{id} AND user_id=#{user} AND status NOT IN ('DELETING','DELETED')
          AND deleted_at IS NULL FOR UPDATE
        """)
    String lockOwned(@Param("id") String id, @Param("user") String user);

    record ExpiredSession(String id, String user) {}

    @Select("""
        SELECT id,user_id FROM sessions WHERE deleted_at IS NULL AND status NOT IN ('DELETING','DELETED')
          AND expires_at <= UTC_TIMESTAMP(6)
        ORDER BY expires_at,id LIMIT 50
        """)
    List<ExpiredSession> expiredSessions();

    @Select("""
        SELECT id FROM sessions WHERE id=#{id} AND user_id=#{user} AND deleted_at IS NULL
          AND status NOT IN ('DELETING','DELETED') AND expires_at <= UTC_TIMESTAMP(6) FOR UPDATE
        """)
    String lockExpired(@Param("id") String id, @Param("user") String user);

    @Select("""
        SELECT id,status,progress FROM deletion_jobs
        WHERE target_type='SESSION' AND target_id=#{session} AND user_id=#{user}
        ORDER BY requested_at DESC,id DESC LIMIT 1
        """)
    Job forSession(@Param("session") String session, @Param("user") String user);

    // 하루가 지나도록 시작하지 않았거나 원본 업로드를 끝내지 못한 답변. 사용자당 진행 중 라운드는 하나라서
    // (uq_rounds_active_user_guard) 남겨 두면 새 면접이 막힌다. 업로드 원본도 24시간 뒤 만료되므로 같은 기준을 쓴다.
    @Update("""
        UPDATE rounds r JOIN sessions s ON s.id=r.session_id
        SET r.status='CANCELLED',r.ended_at=CASE WHEN r.started_at IS NULL THEN NULL
            ELSE COALESCE(r.ended_at,GREATEST(r.started_at,UTC_TIMESTAMP(6))) END
        WHERE s.status='ACTIVE' AND s.deleted_at IS NULL AND (
          (r.status='CREATED' AND r.created_at<=UTC_TIMESTAMP(6)-INTERVAL 24 HOUR)
          OR (r.status IN ('RECORDING','FINALIZING') AND r.capture_config->>'$.mode'='LOCAL_PREVIEW'
              AND r.started_at<=UTC_TIMESTAMP(6)-INTERVAL 24 HOUR))
        """)
    int cancelAbandonedRounds();

    // 기본 질문이 취소되면 면접도 취소다(SessionService.cancel 과 같은 규칙).
    @Update("""
        UPDATE sessions s JOIN rounds r ON r.session_id=s.id AND r.kind='ROOT'
        SET s.status='CANCELLED',s.ended_at=UTC_TIMESTAMP(6)
        WHERE s.status='ACTIVE' AND r.status='CANCELLED'
        """)
    int cancelSessionsOfCancelledRoots();

    // 취소된 답변에는 보고서가 없으니 원본을 30일 동안 둘 이유가 없다. MediaRetention 이 다음 정리 때 지운다.
    @Update("""
        UPDATE media_assets a JOIN rounds r ON r.id=a.round_id
        SET a.expires_at=UTC_TIMESTAMP(6)
        WHERE r.status='CANCELLED' AND a.status='READY' AND a.deleted_at IS NULL AND a.expires_at>UTC_TIMESTAMP(6)
        """)
    int expireCancelledMedia();

    // 관찰 배치는 중복 수신을 막는 해시라서 라운드가 끝나면 필요 없다(스키마: 완료 후 24시간 이내 정리).
    @Delete("""
        DELETE FROM observation_batches WHERE expires_at<=UTC_TIMESTAMP(6)
          AND round_id IN (SELECT id FROM rounds WHERE status IN ('READY','FAILED','CANCELLED'))
        LIMIT 1000
        """)
    int purgeExpiredObservations();

    @Select("SELECT id,status,progress FROM deletion_jobs WHERE id=#{id} AND user_id=#{user} AND target_type='SESSION'")
    Job ownedJob(@Param("id") String id, @Param("user") String user);

    @Update("UPDATE sessions SET status='DELETING',deleted_at=UTC_TIMESTAMP(6) WHERE id=#{id}")
    void markDeleting(String id);

    @Update("""
        UPDATE rounds SET status='CANCELLED',ended_at=CASE WHEN started_at IS NULL THEN NULL
            ELSE COALESCE(ended_at,GREATEST(started_at,UTC_TIMESTAMP(6))) END
        WHERE session_id=#{id} AND status IN ('CREATED','RECORDING','FINALIZING','ANALYZING')
        """)
    void cancelActive(String id);

    @Insert("""
        INSERT INTO deletion_jobs(id,user_id,session_id,target_type,target_id,progress,next_attempt_at)
        VALUES (#{job},#{user},#{session},'SESSION',#{session},
            JSON_OBJECT('access','SUCCEEDED','media','QUEUED','database','QUEUED'),UTC_TIMESTAMP(6))
        """)
    void enqueue(@Param("job") String job, @Param("user") String user, @Param("session") String session);

    @Insert("""
        INSERT INTO deletion_tombstones(id,deletion_job_id,target_type,target_id)
        VALUES (#{id},#{job},'SESSION',#{session})
        """)
    void tombstone(@Param("id") String id, @Param("job") String job, @Param("session") String session);

    @Select("""
        SELECT id FROM sessions WHERE user_id=#{user} AND status NOT IN ('DELETING','DELETED') ORDER BY id
        """)
    List<String> accountSessions(String user);

    @Update("UPDATE users SET status='DELETING',deleted_at=UTC_TIMESTAMP(6) WHERE id=#{id} AND status='ACTIVE'")
    void markAccountDeleting(String id);

    @Update("UPDATE auth_token_families SET revoked_at=UTC_TIMESTAMP(6) WHERE user_id=#{id} AND revoked_at IS NULL")
    void revoke(String id);

    @Insert("""
        INSERT INTO deletion_jobs(id,user_id,target_type,target_id,progress,next_attempt_at)
        VALUES(#{job},#{user},'USER',#{user},JSON_OBJECT('access','SUCCEEDED','sessions','QUEUED','account','QUEUED'),UTC_TIMESTAMP(6))
        """)
    void enqueueAccount(@Param("job") String job, @Param("user") String user);

    @Insert("""
        INSERT INTO deletion_tombstones(id,deletion_job_id,target_type,target_id) VALUES(#{id},#{job},'USER',#{user})
        """)
    void accountTombstone(@Param("id") String id, @Param("job") String job, @Param("user") String user);
}
