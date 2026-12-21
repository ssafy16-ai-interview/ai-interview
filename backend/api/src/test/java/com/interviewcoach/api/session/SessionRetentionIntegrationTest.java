package com.interviewcoach.api.session;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ExtendWith(OutputCaptureExtension.class)
class SessionRetentionIntegrationTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private static final String LOCAL = "{\"mode\":\"LOCAL_PREVIEW\",\"video\":{\"mime_type\":\"video/mp4\"}}";

    @Autowired JdbcTemplate sql;
    @Autowired SessionRetention retention;
    private final List<String> users = new ArrayList<>();
    private final List<String> sessions = new ArrayList<>();

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        properties.add("JWT_SIGNING_KEY", () -> Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY));
    }

    @AfterEach
    void cleanup() {
        for (String session : sessions) {
            sql.update("DELETE o FROM observation_batches o JOIN rounds r ON r.id=o.round_id WHERE r.session_id=?", session);
            sql.update("DELETE a FROM media_assets a JOIN rounds r ON r.id=a.round_id WHERE r.session_id=?", session);
            sql.update("DELETE FROM rounds WHERE session_id=? AND kind<>'ROOT'", session);
            sql.update("DELETE FROM rounds WHERE session_id=?", session);
            sql.update("DELETE FROM sessions WHERE id=?", session);
        }
        for (String user : users) sql.update("DELETE FROM users WHERE id=?", user);
    }

    @Test
    void abandonedRoundsAreCancelledAndNoLongerBlockTheUser(CapturedOutput output) {
        String unstarted = session();
        String unstartedRoot = round(unstarted, 1, "ROOT", null, "CREATED", "{}", 25, false);

        String answered = session();
        String answeredRoot = round(answered, 1, "ROOT", null, "READY", LOCAL, 30, true);
        String retry = round(answered, 2, "RETRY", answeredRoot, "CREATED", "{}", 25, false);

        String upload = session();
        String uploadRoot = round(upload, 1, "ROOT", null, "FINALIZING", LOCAL, 25, true);
        String original = media(uploadRoot);

        String fresh = session();
        String freshRoot = round(fresh, 1, "ROOT", null, "CREATED", "{}", 1, false);

        retention.closeAbandoned();

        assertThat(status("rounds", unstartedRoot)).isEqualTo("CANCELLED");
        assertThat(status("sessions", unstarted)).isEqualTo("CANCELLED");
        // 다시 답변만 버려졌으면 앞선 답변이 있는 면접은 계속 열려 있다
        assertThat(status("rounds", retry)).isEqualTo("CANCELLED");
        assertThat(status("rounds", answeredRoot)).isEqualTo("READY");
        assertThat(status("sessions", answered)).isEqualTo("ACTIVE");
        assertThat(status("rounds", uploadRoot)).isEqualTo("CANCELLED");
        assertThat(status("sessions", upload)).isEqualTo("CANCELLED");
        assertThat(sql.queryForObject("SELECT expires_at<=UTC_TIMESTAMP(6) FROM media_assets WHERE id=?",
            Boolean.class, original)).isTrue();
        assertThat(status("rounds", freshRoot)).isEqualTo("CREATED");
        assertThat(status("sessions", fresh)).isEqualTo("ACTIVE");
        // 운영 첫 정리에서 취소가 일어났는데 건수 로그가 없었다. 정리 결과는 한 줄로 남아야 한다.
        assertThat(output).contains("Retention sweep: cancelled 3 rounds and 2 sessions");
    }

    @Test
    void expiredObservationBatchesArePurgedOnlyAfterTheRoundEnds() {
        String finished = session();
        String finishedRoot = round(finished, 1, "ROOT", null, "READY", LOCAL, 30, true);
        String active = session();
        String activeRoot = round(active, 1, "ROOT", null, "ANALYZING", LOCAL, 30, true);
        String old = batch(finishedRoot, 0, 25);
        String recent = batch(finishedRoot, 1, 1);
        String stillNeeded = batch(activeRoot, 0, 25);

        retention.closeAbandoned();

        assertThat(exists(old)).isFalse();
        assertThat(exists(recent)).isTrue();
        assertThat(exists(stillNeeded)).isTrue();
    }

    private String session() {
        String user = UUID.randomUUID().toString();
        String session = UUID.randomUUID().toString();
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("""
            INSERT INTO sessions (id, user_id, settings_snapshot, policy_version, created_at)
            VALUES (?, ?, JSON_OBJECT(), 'test', UTC_TIMESTAMP(6) - INTERVAL 2 DAY)
            """, session, user);
        users.add(user);
        sessions.add(session);
        return session;
    }

    private String round(String session, int sequence, String kind, String retryOf, String status, String capture,
                         int hoursAgo, boolean started) {
        String id = UUID.randomUUID().toString();
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, retry_of_round_id, sequence_no, kind, status, question_snapshot,
                question_category, rubric_snapshot, capture_config, stage_status, created_at, started_at, ended_at)
            SELECT ?, s.id, s.user_id, ?, ?, ?, ?, '테스트 질문', 'GENERAL', JSON_OBJECT(), CAST(? AS JSON), JSON_OBJECT(),
                UTC_TIMESTAMP(6) - INTERVAL ? HOUR,
                IF(?, UTC_TIMESTAMP(6) - INTERVAL ? HOUR, NULL),
                IF(? AND ? IN ('READY','ANALYZING','FINALIZING'), UTC_TIMESTAMP(6) - INTERVAL ? HOUR, NULL)
            FROM sessions s WHERE s.id=?
            """, id, retryOf, sequence, kind, status, capture, hoursAgo, started, hoursAgo, started, status, hoursAgo,
            session);
        return id;
    }

    private String media(String round) {
        String id = UUID.randomUUID().toString();
        sql.update("""
            INSERT INTO media_assets (id, round_id, kind, mime_type, object_key, status, size_bytes, duration_ms, checksum)
            VALUES (?, ?, 'ORIGINAL_VIDEO', 'video/mp4', ?, 'READY', 10, 1000, REPEAT('a', 64))
            """, id, round, "originals/" + id + ".mp4");
        return id;
    }

    private String batch(String round, int sequence, int hoursAgo) {
        String id = UUID.randomUUID().toString();
        sql.update("""
            INSERT INTO observation_batches (id, round_id, stream_id, batch_sequence, payload_hash, object_key,
                received_at, expires_at)
            VALUES (?, ?, ?, ?, REPEAT('b', 64), ?, UTC_TIMESTAMP(6) - INTERVAL ? HOUR,
                UTC_TIMESTAMP(6) - INTERVAL ? HOUR + INTERVAL 24 HOUR)
            """, id, round, round, sequence, "inline/" + id, hoursAgo, hoursAgo);
        return id;
    }

    private String status(String table, String id) {
        return sql.queryForObject("SELECT status FROM " + table + " WHERE id=?", String.class, id);
    }

    private boolean exists(String batch) {
        return sql.queryForObject("SELECT COUNT(*) FROM observation_batches WHERE id=?", Integer.class, batch) == 1;
    }
}
