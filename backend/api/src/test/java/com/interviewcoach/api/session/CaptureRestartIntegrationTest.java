package com.interviewcoach.api.session;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** C-53: 녹화 중에 떠났던 질문을 같은 라운드에서 처음부터 다시 녹화한다. 이전 시도의 전사·관측이 섞이면 안 된다. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CaptureRestartIntegrationTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private static final String INTERNAL_TOKEN = HexFormat.of().formatHex(new SecureRandom().generateSeed(24));
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final String user = id();
    private final String session = id();
    private final String round = id();
    private final String oldStream = id();

    @Autowired JdbcTemplate sql;
    @Autowired SessionService sessions;
    @LocalServerPort int port;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("JWT_SIGNING_KEY", () -> Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY));
        properties.add("INTERNAL_API_TOKEN", () -> INTERNAL_TOKEN);
    }

    @BeforeEach
    void seed() {
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, question_snapshot, question_category,
                                rubric_snapshot, capture_config, stage_status)
            VALUES (?, ?, ?, 1, 'ROOT', '최근 프로젝트를 설명해 주세요.', 'EXPERIENCE', JSON_OBJECT(), JSON_OBJECT(), JSON_OBJECT())
            """, round, session, user);
    }

    @AfterEach
    void clean() {
        sql.update("DELETE FROM behavior_events WHERE round_id = ?", round);
        sql.update("DELETE FROM observation_quality WHERE round_id = ?", round);
        sql.update("DELETE FROM observation_batches WHERE round_id = ?", round);
        sql.update("DELETE s FROM transcript_spans s JOIN transcript_revisions t ON s.transcript_revision_id = t.id "
            + "WHERE t.round_id = ?", round);
        sql.update("DELETE FROM transcript_revisions WHERE round_id = ?", round);
        sql.update("DELETE FROM rounds WHERE id = ?", round);
        sql.update("DELETE FROM sessions WHERE id = ?", session);
        sql.update("DELETE FROM users WHERE id = ?", user);
    }

    @Test
    void restartStartsANewAttemptAndDropsTheAbandonedOne() throws Exception {
        var first = sessions.startCapture(user, round, body("{\"video\":{\"mime_type\":\"video/webm\"}}"));
        assertThat(first.input_revision()).isEqualTo(1);
        // 떠난 뒤 vision 이 끊긴 스트림에서 받은 만큼 보낸 결과
        assertThat(post("observations", observation(1)).statusCode()).isEqualTo(202);
        assertThat(post("transcripts", transcript(1)).statusCode()).isEqualTo(201);
        assertThat(stage("nonverbal")).isEqualTo("OBSERVED");

        // restart 가 없으면 지금처럼 같은 시작을 돌려준다(촬영 시작 재시도)
        assertThat(sessions.startCapture(user, round, body("{\"video\":{\"mime_type\":\"video/webm\"}}"))).isEqualTo(first);

        var again = sessions.startCapture(user, round,
            body("{\"video\":{\"mime_type\":\"video/mp4\"},\"restart\":true}"));
        assertThat(again.status()).isEqualTo("RECORDING");
        assertThat(again.input_revision()).isEqualTo(2);
        assertThat(again.started_at()).isAfterOrEqualTo(first.started_at());
        assertThat(sql.queryForObject("SELECT JSON_UNQUOTE(capture_config->'$.video.mime_type') FROM rounds WHERE id = ?",
            String.class, round)).isEqualTo("video/mp4");
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM transcript_revisions WHERE round_id = ?", Integer.class, round))
            .isZero();
        assertThat(sql.queryForObject("SELECT JSON_LENGTH(stage_status) FROM rounds WHERE id = ?", Integer.class, round))
            .isZero();
        // 이전 시도의 관측은 남아도 보고서가 읽는 현재 버전에는 없다
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM behavior_events WHERE round_id = ? AND observation_revision = 2",
            Integer.class, round)).isZero();
        // 이전 스트림의 늦은 결과는 거절된다
        assertThat(post("transcripts", transcript(1)).statusCode()).isEqualTo(409);
        assertThat(post("observations", observation(1).replace("\"batch_sequence\":0", "\"batch_sequence\":1"))
            .statusCode()).isEqualTo(409);
        // 새 시도의 결과는 받는다
        assertThat(post("transcripts", transcript(2).replace(oldStream, id())).statusCode()).isEqualTo(201);

        sessions.endCapture(user, round);
        assertThatThrownBy(() -> sessions.startCapture(user, round,
            body("{\"video\":{\"mime_type\":\"video/webm\"},\"restart\":true}")))
            .isInstanceOfSatisfying(SessionService.Failure.class, e -> assertThat(e.status).isEqualTo(409));
    }

    @Test
    void restartMustBeBoolean() {
        assertThatThrownBy(() -> sessions.startCapture(user, round,
            body("{\"video\":{\"mime_type\":\"video/webm\"},\"restart\":\"yes\"}")))
            .isInstanceOfSatisfying(SessionService.Failure.class, e -> assertThat(e.status).isEqualTo(422));
        assertThat(sql.queryForObject("SELECT status FROM rounds WHERE id = ?", String.class, round)).isEqualTo("CREATED");
    }

    private HttpResponse<String> post(String path, String body) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/internal/v1/rounds/" + round + "/" + path))
                .header("Authorization", "Bearer " + INTERNAL_TOKEN).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private String observation(int revision) {
        return """
            {"schema_version":"1","input_revision":%d,"stream_id":"%s","batch_sequence":0,
             "events":[{"type":"HAND_NEAR_FACE","start_ms":1000,"end_ms":2500,"measurements":{}}],
             "quality":[{"metric_key":"HAND_NEAR_FACE","valid_intervals":[[0,5000]],"quality_flags":[],"effective_fps":5}]}
            """.formatted(revision, oldStream);
    }

    private String transcript(int revision) {
        return """
            {"schema_version":"1","input_revision":%d,"stream_id":"%s","model_version":"test",
             "spans":[{"sequence":0,"start_ms":0,"end_ms":1000,"text":"앞부분 답변입니다."}]}
            """.formatted(revision, oldStream);
    }

    private String stage(String name) {
        return sql.queryForObject("SELECT JSON_UNQUOTE(JSON_EXTRACT(stage_status, ?)) FROM rounds WHERE id = ?",
            String.class, "$." + name, round);
    }

    private static JsonNode body(String json) {
        return JSON.readTree(json);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
