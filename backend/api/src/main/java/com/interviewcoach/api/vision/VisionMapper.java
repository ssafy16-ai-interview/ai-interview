package com.interviewcoach.api.vision;

import java.util.List;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
interface VisionMapper {
    record RoundState(int revision, String status) {}
    record Metric(String key, String id) {}

    @Select("SELECT input_revision, status FROM rounds WHERE id=#{id} AND user_id=#{user}")
    RoundState ownedRound(@Param("id") String id, @Param("user") String user);

    /** 최신 외부 전사 처리(EXTERNAL_STT) 기록이 지금 정책 버전의 동의인지. 기록이 없으면 null. */
    @Select("""
        SELECT accepted AND policy_version=#{version} FROM consent_records WHERE user_id=#{user} AND purpose='EXTERNAL_STT'
        ORDER BY recorded_at DESC,id DESC LIMIT 1
        """)
    Boolean externalSttAccepted(@Param("user") String user, @Param("version") String version);

    @Select("SELECT input_revision, status FROM rounds WHERE id=#{id} FOR UPDATE")
    RoundState lockRound(String id);

    // ---- 관찰 배치 ----

    @Select("""
        SELECT payload_hash FROM observation_batches
        WHERE round_id=#{round} AND stream_id=#{stream} AND batch_sequence=#{sequence}
        """)
    String batchHash(@Param("round") String round, @Param("stream") String stream, @Param("sequence") int sequence);

    @Insert("""
        INSERT INTO observation_batches (id, round_id, stream_id, batch_sequence, observation_revision, payload_hash, object_key)
        VALUES (#{id}, #{round}, #{stream}, #{sequence}, #{revision}, #{hash}, #{key})
        """)
    void insertBatch(@Param("id") String id, @Param("round") String round, @Param("stream") String stream,
                     @Param("sequence") int sequence, @Param("revision") int revision,
                     @Param("hash") String hash, @Param("key") String key);

    @Select("SELECT metric_key, id FROM metric_definitions WHERE definition_version='nonverbal-v1'")
    List<Metric> metrics();

    @Insert("""
        INSERT INTO behavior_events (id, round_id, metric_id, event_key, observation_revision, start_ms, end_ms,
                                     verification, measurements, model_version)
        VALUES (#{id}, #{round}, #{metric}, #{key}, #{revision}, #{start}, #{end}, 'CANDIDATE', #{measurements}, #{model})
        """)
    void insertEvent(@Param("id") String id, @Param("round") String round, @Param("metric") String metric,
                     @Param("key") String key, @Param("revision") int revision, @Param("start") int start,
                     @Param("end") int end, @Param("measurements") String measurements, @Param("model") String model);

    @Insert("""
        INSERT INTO observation_quality (id, round_id, metric_id, observation_revision, valid_duration_ms,
                                         valid_intervals, effective_fps, coverage_ratio, quality_flags)
        VALUES (#{id}, #{round}, #{metric}, #{revision}, #{duration}, #{intervals}, #{fps}, #{coverage}, #{flags})
        ON DUPLICATE KEY UPDATE valid_duration_ms=VALUES(valid_duration_ms), valid_intervals=VALUES(valid_intervals),
            effective_fps=VALUES(effective_fps), coverage_ratio=VALUES(coverage_ratio), quality_flags=VALUES(quality_flags)
        """)
    void upsertQuality(@Param("id") String id, @Param("round") String round, @Param("metric") String metric,
                       @Param("revision") int revision, @Param("duration") int duration,
                       @Param("intervals") String intervals, @Param("fps") double fps,
                       @Param("coverage") double coverage, @Param("flags") String flags);

    /** 품질이 실린 마지막 배치를 받으면 비언어 관측이 끝난 것이다. 보고서 조립은 NonverbalReports 가 맡는다. */
    @Update("UPDATE rounds SET stage_status=JSON_SET(stage_status,'$.nonverbal','OBSERVED') WHERE id=#{round}")
    void markObserved(String round);

    // ---- 조각 STT 전사 ----

    @Select("SELECT COUNT(*) FROM transcript_revisions WHERE id=#{id} AND round_id=#{round}")
    int transcriptExists(@Param("id") String id, @Param("round") String round);

    @Insert("""
        INSERT INTO transcript_revisions (id, round_id, revision_no, source, model_version)
        SELECT #{id}, #{round}, COALESCE(MAX(revision_no), 0) + 1, 'STT', #{model}
        FROM transcript_revisions WHERE round_id=#{round}
        """)
    void openTranscript(@Param("id") String id, @Param("round") String round, @Param("model") String model);

    @Insert("""
        INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text)
        VALUES (#{id}, #{transcript}, #{sequence}, #{start}, #{end}, #{text})
        """)
    void addSpan(@Param("id") String id, @Param("transcript") String transcript, @Param("sequence") int sequence,
                 @Param("start") int start, @Param("end") int end, @Param("text") String text);

    @Update("UPDATE transcript_revisions SET status='FINAL', finalized_at=UTC_TIMESTAMP(6) WHERE id=#{id}")
    void finalizeTranscript(String id);

    /** 말이 없던 답변: 언어 평가를 건너뛴다(빈 전사로 LLM 을 부르지 않는다). */
    @Update("""
        UPDATE rounds SET stage_status=JSON_SET(stage_status,'$.transcript','SUCCEEDED','$.language','SKIPPED')
        WHERE id=#{round}
        """)
    void markSilent(String round);
}
