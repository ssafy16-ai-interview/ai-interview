package com.interviewcoach.api.vision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import com.interviewcoach.api.media.AnalysisVideoSource;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 언어 결과가 없는 라운드(말 없음·언어 실패)도 비언어 관측이 끝나면 READY 보고서가 된다. */
@SpringBootTest
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NonverbalOnlyReportTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private final String user = id();
    private final String session = id();
    private final String round = id();
    private final String stream = id();
    private final String media = id();

    @Autowired JdbcTemplate sql;
    @Autowired InternalIntake intake;
    @Autowired AnalysisVideoSource originals;

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY);
        properties.add("JWT_SIGNING_KEY", () -> key);
    }

    @BeforeEach
    void seed() {
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
    }

    @AfterEach
    void clean() {
        sql.update("DELETE f FROM feedback_items f JOIN reports r ON f.report_id = r.id WHERE r.round_id = ?", round);
        sql.update("DELETE FROM reports WHERE round_id = ?", round);
        sql.update("DELETE FROM behavior_events WHERE round_id = ?", round);
        sql.update("DELETE FROM observation_quality WHERE round_id = ?", round);
        sql.update("DELETE FROM observation_batches WHERE round_id = ?", round);
        sql.update("DELETE s FROM transcript_spans s JOIN transcript_revisions t ON s.transcript_revision_id = t.id "
            + "WHERE t.round_id = ?", round);
        sql.update("DELETE FROM transcript_revisions WHERE round_id = ?", round);
        sql.update("DELETE FROM media_assets WHERE round_id = ?", round);
        sql.update("DELETE FROM rounds WHERE id = ?", round);
        sql.update("DELETE FROM sessions WHERE id = ?", session);
        sql.update("DELETE FROM consent_records WHERE user_id = ?", user);
        sql.update("DELETE FROM users WHERE id = ?", user);
    }

    @Test
    void silentAnswerBecomesReadyWithNonverbalCardsOnly() {
        insertRound("FINALIZING", "JSON_OBJECT()");
        intake.transcript(round, """
            {"schema_version":"1","input_revision":1,"stream_id":"%s","model_version":"test","spans":[]}
            """.formatted(stream));
        assertThat(stage("language")).isEqualTo("SKIPPED");

        intake.observations(round, observation());

        awaitReady();
        assertThat(sql.queryForObject("SELECT JSON_CONTAINS(limitations, '\"LANGUAGE_SKIPPED_NO_SPEECH\"') FROM reports "
            + "WHERE round_id = ? AND status = 'READY'", Integer.class, round)).isEqualTo(1);
        assertThat(sql.queryForObject("""
            SELECT d.metric_key FROM feedback_items f JOIN reports r ON r.id = f.report_id
            JOIN metric_definitions d ON d.id = f.metric_id WHERE r.round_id = ? AND f.category = 'NONVERBAL'
            """, String.class, round)).isEqualTo("HAND_NEAR_FACE");
        assertThat(stage("nonverbal")).isEqualTo("SUCCEEDED");
        assertThat(stage("language")).isEqualTo("SKIPPED");
    }

    @Test
    void languageFailureStillAcceptsObservationsAndPublishesNonverbalReport() {
        // 언어 평가가 기한을 넘겨 라운드가 FAILED 가 된 뒤에 비언어 관측이 도착한다
        insertRound("FAILED", "JSON_OBJECT('transcript','SUCCEEDED','language','FAILED')");
        String transcript = id();
        sql.update("INSERT INTO transcript_revisions (id, round_id, status, source) VALUES (?, ?, 'OPEN', 'STT')",
            transcript, round);
        sql.update("INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text) "
            + "VALUES (?, ?, 0, 0, 1000, '답변입니다.')", id(), transcript);
        sql.update("UPDATE transcript_revisions SET status = 'FINAL', finalized_at = UTC_TIMESTAMP(6) WHERE id = ?",
            transcript);

        intake.observations(round, observation());

        awaitReady();
        assertThat(sql.queryForObject("SELECT JSON_CONTAINS(limitations, '\"LANGUAGE_UNAVAILABLE\"') FROM reports "
            + "WHERE round_id = ? AND status = 'READY'", Integer.class, round)).isEqualTo(1);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reports WHERE round_id = ?", Integer.class, round)).isEqualTo(1);
    }

    @Test
    void visionCanRetryTheMp4AfterLanguageFailureUntilNonverbalIsObserved() {
        // MP4 조기 분석이 전사만 보내고 실패한 뒤 언어 평가가 실패했다. 브라우저는 원본으로 다시 분석을 요청한다.
        insertRound("ANALYZING", "JSON_OBJECT('upload','SUCCEEDED','transcript','SUCCEEDED','language','QUEUED')");
        sql.update("INSERT INTO consent_records (id, user_id, purpose, policy_version, accepted) "
            + "VALUES (?, ?, 'RECORDING_STORAGE', 'test', TRUE)", id(), user);
        sql.update("""
            INSERT INTO media_assets (id, round_id, kind, mime_type, object_key, status, size_bytes, duration_ms, checksum)
            VALUES (?, ?, 'ORIGINAL_VIDEO', 'video/mp4', ?, 'READY', 1024, 60000, REPEAT('a', 64))
            """, media, round, "test/" + media + ".mp4");
        String spoken = """
            {"schema_version":"1","input_revision":1,"stream_id":"%s","model_version":"test",
             "spans":[{"sequence":0,"start_ms":0,"end_ms":1000,"text":"답변입니다."}]}
            """.formatted(stream);
        intake.transcript(round, spoken);
        // StoredAnalysisResultHandler 가 언어 평가 FAILED 결과로 남기는 상태(StoredAnalysisResultTest 에서 검증)
        sql.update("UPDATE rounds SET status = 'FAILED', stage_status = JSON_SET(stage_status, '$.language', 'FAILED') "
            + "WHERE id = ?", round);

        assertThat(originals.available(round, media, 1)).isTrue();
        assertThat(intake.transcript(round, spoken).duplicate()).isTrue();
        assertThatThrownBy(() -> intake.transcript(round, spoken.replace(stream, id())))
            .isInstanceOf(InternalIntake.Rejected.class);

        intake.observations(round, observation());

        awaitReady();
        assertThat(sql.queryForObject("SELECT JSON_CONTAINS(limitations, '\"LANGUAGE_UNAVAILABLE\"') FROM reports "
            + "WHERE round_id = ? AND status = 'READY'", Integer.class, round)).isEqualTo(1);
        assertThat(originals.available(round, media, 1)).isFalse();
    }

    @Test
    void failedRoundStillRejectsLateTranscripts() {
        insertRound("FAILED", "JSON_OBJECT('language','FAILED')");

        assertThatThrownBy(() -> intake.transcript(round, """
            {"schema_version":"1","input_revision":1,"stream_id":"%s","model_version":"test","spans":[]}
            """.formatted(stream))).isInstanceOf(InternalIntake.Rejected.class);
    }

    private void insertRound(String status, String stages) {
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot,
                                question_category, rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', ?, '최근 프로젝트를 설명해 주세요.', 'EXPERIENCE', JSON_OBJECT(), JSON_OBJECT(),
                    %s, UTC_TIMESTAMP(6) - INTERVAL 1 MINUTE, UTC_TIMESTAMP(6))
            """.formatted(stages), round, session, user, status);
    }

    private String observation() {
        return """
            {"schema_version":"1","input_revision":1,"stream_id":"%s","batch_sequence":0,
             "events":[{"type":"HAND_NEAR_FACE","start_ms":1000,"end_ms":2500,"measurements":{}}],
             "quality":[{"metric_key":"HAND_NEAR_FACE","valid_intervals":[[0,60000]],"quality_flags":[],"effective_fps":5}]}
            """.formatted(stream);
    }

    private void awaitReady() {
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() ->
            assertThat(sql.queryForObject("SELECT status FROM rounds WHERE id = ?", String.class, round)).isEqualTo("READY"));
    }

    private String stage(String name) {
        return sql.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(stage_status, ?)) FROM rounds WHERE id = ?",
            String.class, "$." + name, round);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
