package com.interviewcoach.api.session;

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

    @Select("""
        SELECT id,status,progress FROM deletion_jobs
        WHERE target_type='SESSION' AND target_id=#{session} AND user_id=#{user}
        ORDER BY requested_at DESC,id DESC LIMIT 1
        """)
    Job forSession(@Param("session") String session, @Param("user") String user);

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
}
