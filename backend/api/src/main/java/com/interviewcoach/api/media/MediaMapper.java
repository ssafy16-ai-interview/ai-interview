package com.interviewcoach.api.media;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface MediaMapper {
    record Capture(String status, String mime, int limitSeconds) {}
    record Asset(String id, String roundId, String status, String mime, String objectKey, long size,
                 Integer duration, String manifestHash, Integer expectedChunks, LocalDateTime expiresAt,
                 LocalDateTime uploadExpiresAt, int answerLimit, String roundStatus) {}
    record Chunk(int sequence, String key, String checksum, int byteCount) {}
    record AnalysisOriginal(String key, long size) {}
    record AnalysisUpload(String status, long size, String checksum) {}

    // 언어 평가만 실패해 FAILED 가 된 라운드도 비언어 관측이 아직 없으면 vision 이 원본을 다시 읽을 수 있다.
    // 그 관측으로 NonverbalReports 가 비언어만의 READY 판을 만든다(InternalIntake 는 FAILED 에도 관측을 받는다).
    @Select("""
        SELECT a.object_key AS `key`, a.size_bytes AS size
        FROM media_assets a JOIN rounds r ON r.id = a.round_id
        JOIN sessions s ON s.id = r.session_id AND s.user_id = r.user_id
        JOIN users u ON u.id = r.user_id AND u.status = 'ACTIVE'
        WHERE a.id = #{media} AND r.id = #{round} AND r.input_revision = #{revision}
            AND (r.status IN ('FINALIZING','ANALYZING','PARTIAL_READY')
                 OR (r.status = 'FAILED' AND JSON_UNQUOTE(JSON_EXTRACT(r.stage_status, '$.language')) = 'FAILED'
                     AND JSON_EXTRACT(r.stage_status, '$.nonverbal') IS NULL))
            AND s.status = 'ACTIVE'
            AND s.deleted_at IS NULL AND s.expires_at > UTC_TIMESTAMP(6)
            AND a.status = 'READY' AND a.kind = 'ORIGINAL_VIDEO' AND a.mime_type = 'video/mp4'
            AND a.deleted_at IS NULL AND a.expires_at > UTC_TIMESTAMP(6)
            AND (SELECT accepted FROM consent_records WHERE user_id = r.user_id AND purpose = 'RECORDING_STORAGE'
                ORDER BY recorded_at DESC, id DESC LIMIT 1) = TRUE
        """)
    AnalysisOriginal analysisOriginal(@Param("round") String round, @Param("media") String media,
                                      @Param("revision") int revision);

    @Select("""
        SELECT a.status, a.size_bytes AS size, a.checksum
        FROM media_assets a JOIN rounds r ON r.id = a.round_id
        JOIN sessions s ON s.id = r.session_id AND s.user_id = r.user_id
        JOIN users u ON u.id = r.user_id AND u.status = 'ACTIVE'
        WHERE a.id = #{media} AND r.id = #{round} AND r.input_revision = #{revision}
            AND (r.status IN ('FINALIZING','ANALYZING','PARTIAL_READY')
                 OR (r.status = 'FAILED' AND JSON_UNQUOTE(JSON_EXTRACT(r.stage_status, '$.language')) = 'FAILED'
                     AND JSON_EXTRACT(r.stage_status, '$.nonverbal') IS NULL))
            AND s.status = 'ACTIVE'
            AND s.deleted_at IS NULL AND s.expires_at > UTC_TIMESTAMP(6)
            AND a.kind = 'ORIGINAL_VIDEO' AND a.mime_type = 'video/mp4' AND a.deleted_at IS NULL
            AND ((a.status = 'UPLOADING' AND a.created_at + INTERVAL 24 HOUR > UTC_TIMESTAMP(6))
                 OR (a.status = 'READY' AND a.expires_at > UTC_TIMESTAMP(6)))
            AND (SELECT accepted FROM consent_records WHERE user_id = r.user_id AND purpose = 'RECORDING_STORAGE'
                ORDER BY recorded_at DESC, id DESC LIMIT 1) = TRUE
        """)
    AnalysisUpload analysisUpload(@Param("round") String round, @Param("media") String media,
                                  @Param("revision") int revision);

    @Select("""
        SELECT sequence, object_key, checksum, byte_count FROM upload_chunks
        WHERE media_id = #{id} AND sequence = #{sequence} AND expires_at > UTC_TIMESTAMP(6)
        """)
    Chunk analysisChunk(@Param("id") String id, @Param("sequence") int sequence);

    @Select("SELECT id FROM users WHERE id = #{user} AND status = 'ACTIVE' FOR UPDATE")
    String lockUser(@Param("user") String user);

    @Select("""
        SELECT r.status, JSON_UNQUOTE(r.capture_config->'$.video.mime_type'), s.answer_limit_sec
        FROM rounds r JOIN sessions s ON s.id = r.session_id AND s.user_id = r.user_id
        WHERE r.id = #{round} AND r.user_id = #{user} AND s.deleted_at IS NULL AND s.status = 'ACTIVE'
            AND s.expires_at > UTC_TIMESTAMP(6)
            AND r.capture_config->>'$.mode' = 'LOCAL_PREVIEW'
        FOR UPDATE
        """)
    Capture lockCapture(@Param("round") String round, @Param("user") String user);

    @Select("""
        SELECT id FROM media_assets WHERE round_id = #{round} AND kind = 'ORIGINAL_VIDEO'
            AND status IN ('UPLOADING','FINALIZING','READY') LIMIT 1
        """)
    String activeAsset(@Param("round") String round);

    @Insert("""
        INSERT INTO media_assets (id, round_id, kind, mime_type, created_at, expires_at)
        VALUES (#{id}, #{round}, 'ORIGINAL_VIDEO', #{mime}, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) + INTERVAL 30 DAY)
        """)
    void create(@Param("id") String id, @Param("round") String round, @Param("mime") String mime);

    @Insert("""
        INSERT INTO consent_records (id, user_id, purpose, policy_version, accepted, recorded_at)
        VALUES (#{id}, #{user}, 'RECORDING_STORAGE', #{version}, TRUE, UTC_TIMESTAMP(6))
        """)
    void recordConsent(@Param("id") String id, @Param("user") String user, @Param("version") String version);

    @Update("UPDATE rounds SET capture_config=JSON_SET(capture_config,'$.object_storage','mock-local') WHERE id=#{round}")
    void markLocalStorage(String round);

    @Update("UPDATE rounds SET capture_config=JSON_SET(capture_config,'$.mp4_chunk_bytes',#{bytes}) WHERE id=#{round}")
    void setMp4ChunkBytes(@Param("round") String round, @Param("bytes") int bytes);

    @Select("SELECT CAST(capture_config->>'$.mp4_chunk_bytes' AS UNSIGNED) FROM rounds WHERE id=#{round}")
    Integer mp4ChunkBytes(@Param("round") String round);

    @Select("""
        SELECT accepted FROM consent_records WHERE user_id=#{user} AND purpose='RECORDING_STORAGE'
          ORDER BY recorded_at DESC,id DESC LIMIT 1
        """)
    Boolean recordingAllowed(String user);

    @Select("""
        SELECT a.id, a.round_id, a.status AS media_status, a.mime_type, a.object_key, a.size_bytes,
            a.duration_ms, a.manifest_hash, a.expected_chunks, a.expires_at,
            a.created_at + INTERVAL 24 HOUR AS upload_expires_at, s.answer_limit_sec, r.status AS round_status
        FROM media_assets a JOIN rounds r ON r.id = a.round_id
        JOIN sessions s ON s.id = r.session_id AND s.user_id = r.user_id
        JOIN users u ON u.id = r.user_id AND u.status = 'ACTIVE'
        WHERE a.id = #{id} AND r.user_id = #{user} AND a.kind = 'ORIGINAL_VIDEO'
            AND a.deleted_at IS NULL AND a.status NOT IN ('DELETING','DELETED')
            AND s.deleted_at IS NULL AND s.status NOT IN ('DELETING','DELETED') AND s.expires_at > UTC_TIMESTAMP(6)
        """)
    Asset findOwned(@Param("id") String id, @Param("user") String user);

    @Select("SELECT sequence, object_key, checksum, byte_count FROM upload_chunks WHERE media_id = #{id} ORDER BY sequence")
    List<Chunk> chunks(@Param("id") String id);

    @Insert("""
        INSERT INTO upload_chunks (media_id, sequence, object_key, checksum, byte_count, received_at, expires_at)
        VALUES (#{id}, #{sequence}, #{key}, #{checksum}, #{size}, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6) + INTERVAL 24 HOUR)
        """)
    void saveChunk(@Param("id") String id, @Param("sequence") int sequence, @Param("key") String key,
                    @Param("checksum") String checksum, @Param("size") int size);

    @Update("""
        UPDATE media_assets SET status='READY', object_key=#{key}, size_bytes=#{size}, duration_ms=#{duration},
            checksum=#{checksum}, manifest_hash=#{manifest}, expected_chunks=#{count},
            expires_at=UTC_TIMESTAMP(6) + INTERVAL 30 DAY
        WHERE id=#{id} AND status='UPLOADING'
        """)
    void ready(@Param("id") String id, @Param("key") String key, @Param("size") long size,
               @Param("duration") int duration, @Param("checksum") String checksum, @Param("manifest") String manifest,
               @Param("count") int count);

    @Update("UPDATE rounds SET duration_ms=#{duration} WHERE id=#{round} AND status='FINALIZING'")
    void saveDuration(@Param("round") String round, @Param("duration") int duration);
}
