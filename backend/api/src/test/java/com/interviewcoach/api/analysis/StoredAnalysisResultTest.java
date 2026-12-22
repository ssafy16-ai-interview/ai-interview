package com.interviewcoach.api.analysis;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class StoredAnalysisResultTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private static final String TEST_VHOST = System.getenv("PIPE_TEST_RABBITMQ_VHOST");
    private final String user = id();
    private final String otherUser = id();
    private final String session = id();
    private final String olderSession = id();
    private final String olderRound = id();
    private final String olderTranscript = id();
    private final String round = id();
    private final String job = id();
    private final String transcript = id();
    private final String span = id();

    @Autowired JdbcTemplate sql;
    @Autowired JsonMapper json;
    @Autowired AnalysisResultHandler handler;
    @Autowired RabbitTemplate rabbit;
    @LocalServerPort int port;
    private AnalysisResultListener listener;

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY);
        properties.add("JWT_SIGNING_KEY", () -> key);
        if (TEST_VHOST != null && TEST_VHOST.startsWith("pipe01-test-")) {
            properties.add("spring.rabbitmq.virtual-host", () -> TEST_VHOST);
            properties.add("analysis.rabbit.results-listener-enabled", () -> true);
        }
    }

    @BeforeEach
    void seed() {
        listener = new AnalysisResultListener(json, handler);
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot,
                                question_category, rubric_snapshot, capture_config, stage_status)
            VALUES (?, ?, ?, 1, 'ROOT', 'ANALYZING', '어떻게 문제를 해결했나요?',
                    'EXPERIENCE', JSON_OBJECT(), JSON_OBJECT(), JSON_OBJECT())
            """, round, session, user);
        sql.update("""
            INSERT INTO transcript_revisions (id, round_id, status, source)
            VALUES (?, ?, 'OPEN', 'STT')
            """, transcript, round);
        sql.update("""
            INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text)
            VALUES (?, ?, 0, 100, 200, '테스트를 작성해 오류를 재현했습니다.')
            """, span, transcript);
        sql.update("UPDATE transcript_revisions SET status = 'FINAL', finalized_at = UTC_TIMESTAMP(6) WHERE id = ?",
            transcript);
        sql.update("""
            INSERT INTO analysis_jobs (id, round_id, stage, status, attempt, lease_token, lease_owner,
                                       lease_expires_at, heartbeat_at, deadline_at, payload_ref)
            VALUES (?, ?, 'LLM_EVALUATE', 'RUNNING', 1, 21, 'test-worker',
                    UTC_TIMESTAMP(6) + INTERVAL 60 SECOND, UTC_TIMESTAMP(6),
                    UTC_TIMESTAMP(6) + INTERVAL 90 SECOND, JSON_OBJECT('transcript_revision_id', ?))
            """, job, round, transcript);
    }

    @AfterEach
    void clean() {
        sql.update("""
            DELETE c FROM chat_citations c JOIN chat_messages m ON m.id=c.message_id
            JOIN chat_conversations t ON t.id=m.conversation_id WHERE t.user_id=?
            """, user);
        sql.update("""
            DELETE m FROM chat_messages m JOIN chat_conversations t ON t.id=m.conversation_id
            WHERE t.user_id=? AND m.role='ASSISTANT'
            """, user);
        sql.update("DELETE m FROM chat_messages m JOIN chat_conversations t ON t.id=m.conversation_id WHERE t.user_id=?", user);
        sql.update("DELETE FROM chat_conversations WHERE user_id=?", user);
        sql.update("DELETE FROM idempotency_keys WHERE user_id=?", user);
        sql.update("DELETE FROM consent_records WHERE user_id=?", user);
        sql.update("DELETE FROM processed_events WHERE round_id = ?", round);
        sql.update("""
            DELETE f FROM followup_sources f JOIN followup_candidates c ON f.candidate_id = c.id
            JOIN reports r ON c.report_id = r.id WHERE r.round_id = ?
            """, round);
        sql.update("DELETE c FROM followup_candidates c JOIN reports r ON c.report_id = r.id WHERE r.round_id = ?", round);
        sql.update("DELETE f FROM feedback_items f JOIN reports r ON f.report_id = r.id WHERE r.round_id = ?", round);
        sql.update("DELETE FROM analysis_jobs WHERE round_id = ?", round);
        sql.update("DELETE FROM reports WHERE round_id IN (?,?)", round, olderRound);
        sql.update("DELETE FROM transcript_spans WHERE transcript_revision_id IN (?,?)", transcript, olderTranscript);
        sql.update("DELETE FROM transcript_revisions WHERE round_id IN (?,?)", round, olderRound);
        sql.update("DELETE FROM rounds WHERE id IN (?,?)", round, olderRound);
        sql.update("DELETE FROM sessions WHERE id = ?", session);
        sql.update("DELETE FROM sessions WHERE id = ?", olderSession);
        sql.update("DELETE FROM auth_token_families WHERE user_id IN (?, ?)", user, otherUser);
        sql.update("DELETE FROM users WHERE id IN (?, ?)", user, otherUser);
    }

    @Test
    void comparesPreviousSameQuestionAndCitesSearchEvidenceOnAnOwnedReport() throws Exception {
        sql.update("INSERT INTO users (id,provider,provider_subject) VALUES (?,'GOOGLE',?)", otherUser, otherUser);
        sql.update("""
            INSERT INTO sessions (id,user_id,settings_snapshot,policy_version,status,created_at,ended_at)
            VALUES (?,?,JSON_OBJECT(),'test','COMPLETED',UTC_TIMESTAMP(6)-INTERVAL 2 HOUR,UTC_TIMESTAMP(6)-INTERVAL 1 HOUR)
            """, olderSession,user);
        sql.update("""
            INSERT INTO rounds (id,session_id,user_id,sequence_no,kind,status,question_snapshot,
                question_category,rubric_snapshot,capture_config,stage_status)
            SELECT ?,?,user_id,1,'ROOT','READY',question_snapshot,question_category,
                rubric_snapshot,capture_config,stage_status FROM rounds WHERE id=?
            """, olderRound,olderSession,round);
        sql.update("INSERT INTO transcript_revisions (id,round_id,source) VALUES (?,?,'STT')", olderTranscript,olderRound);
        sql.update("""
            INSERT INTO transcript_spans (id,transcript_revision_id,sequence,start_ms,end_ms,text)
            VALUES (?,?,0,0,2000,'먼저 문제를 정리했습니다.')
            """, id(),olderTranscript);
        sql.update("UPDATE transcript_revisions SET status='FINAL',finalized_at=UTC_TIMESTAMP(6) WHERE id=?", olderTranscript);
        sql.update("""
            INSERT INTO reports (id,round_id,transcript_revision_id,status,summary,input_snapshot,
                model_version,prompt_version,rubric_version)
            VALUES (?,?,?,'READY','이전 답변',JSON_OBJECT(),'test-model','v1','v1')
            """, id(),olderRound,olderTranscript);
        receive(success(span));
        String report = sql.queryForObject("SELECT id FROM reports WHERE round_id=?", String.class, round);
        String owner = token(user);
        String outsider = token(otherUser);
        try (HttpClient client = HttpClient.newHttpClient()) {
            String transcriptPath = "/rounds/" + round + "/transcript";
            var answer = json.readTree(get(client, transcriptPath, owner).body()).path("data");
            var previous = answer.path("previous_answer_comparison");
            assertThat(previous.path("session_id").asString()).isEqualTo(olderSession);
            assertThat(previous.path("speech_metrics").path("speaking_ms").asInt()).isEqualTo(2000);
            assertThat(previous.path("rubric_version").asString()).isEqualTo("v1");
            assertThat(previous.path("rubric_verdicts").isMissingNode() || previous.path("rubric_verdicts").isNull()).isTrue();
            assertThat(answer.path("speech_metrics").path("speaking_ms").asInt()).isEqualTo(100);
            assertThat(get(client, transcriptPath, outsider).statusCode()).isEqualTo(404);

            String conversations = "/chat/conversations";
            String input = json.writeValueAsString(json.createObjectNode().put("context_report_id", report));
            assertThat(post(client, conversations, owner, input).statusCode()).isEqualTo(422);
            assertThat(post(client, "/consents", owner,
                "{\"purpose\":\"CHAT_AI\",\"policy_version\":\"v2.0\",\"accepted\":true}").statusCode()).isEqualTo(201);
            var created = post(client, conversations, owner, input);
            assertThat(created.statusCode()).isEqualTo(201);
            String thread = conversations + "/" + json.readTree(created.body()).path("data").path("id").asString() + "/messages";
            var reply = post(client, thread, owner, "{\"content\":\"군말을 줄이려면 어떻게 하나요?\"}");
            assertThat(reply.statusCode()).isEqualTo(202);
            String message = "/chat/messages/" + json.readTree(reply.body()).path("data").path("assistant_message_id").asString();
            var response = json.readTree(get(client, message, owner).body()).path("data");
            assertThat(response.path("response_mode").asString()).isEqualTo("GROUNDED");
            assertThat(response.path("model_version").asString()).isEqualTo("lexical-v2");
            var citations = json.readTree(get(client, message + "/citations", owner).body()).path("data");
            assertThat(citations.get(0).path("title").asString()).isEqualTo("군말");
            assertThat(get(client, thread, outsider).statusCode()).isEqualTo(404);
            assertThat(get(client, message + "/citations", outsider).statusCode()).isEqualTo(404);
            var unknown = post(client, thread, owner, "{\"content\":\"해왕성의 궤도에서 중력 가속도를 계산해 주세요.\"}");
            String unknownId = json.readTree(unknown.body()).path("data").path("assistant_message_id").asString();
            assertThat(json.readTree(get(client, "/chat/messages/" + unknownId, owner).body()).path("data")
                .path("response_mode").asString()).isEqualTo("NO_EVIDENCE");
            assertThat(json.readTree(get(client, "/chat/messages/" + unknownId + "/citations", owner).body())
                .path("data").isEmpty()).isTrue();
        }
    }

    @Test
    void storesOnePartialReportAndIgnoresRedelivery() {
        ObjectNode message = success(span);
        receive(message);
        receive(message);
        String report = sql.queryForObject("SELECT id FROM reports WHERE round_id = ? AND status = 'PARTIAL'",
            String.class, round);
        assertThat(sql.queryForObject("SELECT status FROM rounds WHERE id = ?", String.class, round))
            .isEqualTo("PARTIAL_READY");
        assertThat(sql.queryForObject("SELECT observation FROM feedback_items WHERE report_id = ?", String.class, report))
            .isEqualTo("오류 재현 과정을 언급했어요.");
        // 종합 점수 재료: 검증한 판정을 보고서 snapshot 에 둔다(C-47).
        assertThat(sql.queryForObject(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(input_snapshot, '$.rubric_verdicts.OWN_ACTION')) FROM reports WHERE id = ?",
            String.class, report)).isEqualTo("MET");
        assertThat(sql.queryForObject(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(input_snapshot, '$.rubric_verdicts.RESULT')) FROM reports WHERE id = ?",
            String.class, report)).isEqualTo("UNDETERMINED");
        assertThat(sql.queryForObject("""
            SELECT f.transcript_span_id FROM followup_sources f JOIN followup_candidates c ON c.id = f.candidate_id
            WHERE c.report_id = ?
            """, String.class, report)).isEqualTo(span);
        assertThat(sql.queryForObject("SELECT outcome FROM processed_events WHERE round_id = ?", String.class, round))
            .isEqualTo("APPLIED");
        assertThatThrownBy(() -> receive(message.put("model", "changed")))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @Test
    void ignoresEarlierLeaseAndPersistsCurrentFailure() {
        receive(success(span).put("lease_token", 20));
        assertThat(sql.queryForObject("SELECT status FROM analysis_jobs WHERE id = ?", String.class, job))
            .isEqualTo("RUNNING");
        assertThat(reportCount()).isZero();
        ObjectNode failure = envelope().put("status", "FAILED");
        failure.putObject("error").put("code", "LLM_TIMEOUT").put("retryable", true);
        receive(failure);
        receive(failure);
        assertThat(sql.queryForObject("SELECT error_code FROM analysis_jobs WHERE id = ? AND status = 'FAILED'",
            String.class, job)).isEqualTo("LLM_TIMEOUT");
        assertThat(reportCount()).isZero();
        // 언어 실패는 라운드를 닫는다. ANALYZING 에 남으면 진행 중 라운드 제약이 다음 답변을 막는다.
        assertThat(sql.queryForObject("""
            SELECT CONCAT(status, '/', JSON_UNQUOTE(JSON_EXTRACT(stage_status, '$.language')), '/',
                          COALESCE(uq_rounds_active_user_guard, 0))
            FROM rounds WHERE id = ?
            """, String.class, round)).isEqualTo("FAILED/FAILED/0");
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM processed_events WHERE round_id = ? AND outcome = 'APPLIED'",
            Integer.class, round)).isEqualTo(1);
    }

    @Test
    void rejectsEvidenceFromOutsideTheTranscriptAndRollsBack() {
        ObjectNode result = success(span);
        ((ObjectNode) result.path("result").path("followup_candidates").get(0))
            .putArray("source_span_ids").add(id());
        assertThatThrownBy(() -> receive(result)).isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(reportCount()).isZero();
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM processed_events WHERE round_id = ?", Integer.class, round))
            .isZero();
    }

    @Test
    void servesTheStoredReportAndHistoryOnlyToTheirOwner() throws Exception {
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", otherUser, otherUser);
        sql.update("""
            INSERT INTO sessions (id, user_id, settings_snapshot, policy_version, created_at, status)
            VALUES (?, ?, JSON_OBJECT(), 'test', UTC_TIMESTAMP(6) - INTERVAL 1 HOUR, 'COMPLETED')
            """, olderSession, user);
        String bearer = token(user);
        String other = token(otherUser);
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThat(get(client, "/rounds/" + round + "/report", bearer).statusCode()).isEqualTo(409);
            var result = success(span);
            if (TEST_VHOST != null && TEST_VHOST.startsWith("pipe01-test-")) {
                rabbit.send(AnalysisBroker.RESULTS, AnalysisBroker.ANALYSIS_RESULTS,
                    new Message(json.writeValueAsBytes(result)));
                await().atMost(Duration.ofSeconds(10)).until(() -> reportCount() == 1);
            } else {
                receive(result);
            }
            var page = json.readTree(get(client, "/sessions?limit=1", bearer).body()).path("data");
            assertThat(page.path("items").get(0).path("id").asString()).isEqualTo(session);
            String cursor = page.path("next_cursor").asString();
            assertThat(cursor).isNotBlank();
            var next = json.readTree(get(client, "/sessions?limit=1&cursor=" + cursor, bearer).body()).path("data");
            assertThat(next.path("items").get(0).path("id").asString()).isEqualTo(olderSession);
            assertThat(get(client, "/sessions?cursor=invalid", bearer).statusCode()).isEqualTo(400);
            assertThat(get(client, "/sessions/" + session, bearer).statusCode()).isEqualTo(200);
            var status = json.readTree(get(client, "/rounds/" + round + "/status", bearer).body()).path("data");
            assertThat(status.path("status").asString()).isEqualTo("PARTIAL_READY");
            var report = json.readTree(get(client, "/rounds/" + round + "/report", bearer).body()).path("data");
            assertThat(report.path("summary").asString()).isEqualTo("문제 해결의 순서를 설명했어요.");
            assertThat(report.path("report_id")).isEqualTo(status.path("report_id"));
            var answer = json.readTree(get(client, "/rounds/" + round + "/transcript", bearer).body()).path("data");
            assertThat(answer.path("spans").get(0).path("text").asString()).isEqualTo("테스트를 작성해 오류를 재현했습니다.");
            assertThat(get(client, "/sessions/" + session, other).statusCode()).isEqualTo(404);
            assertThat(get(client, "/rounds/" + round + "/report", other).statusCode()).isEqualTo(404);
            assertThat(get(client, "/rounds/" + round + "/transcript", other).statusCode()).isEqualTo(404);
            assertThat(json.readTree(get(client, "/sessions", other).body()).path("data").path("items").isEmpty()).isTrue();
        }
    }

    private HttpResponse<String> get(HttpClient client, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(HttpClient client, String path, String token, String content) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
            .header("Idempotency-Key", id()).POST(HttpRequest.BodyPublishers.ofString(content)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String token(String owner) {
        String family = id();
        sql.update("""
            INSERT INTO auth_token_families (id, user_id, expires_at)
            VALUES (?, ?, UTC_TIMESTAMP(6) + INTERVAL 1 DAY)
            """, family, owner);
        var encoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build();
        var claims = JwtClaimsSet.builder().issuer("interview-api").subject(owner).claim("sid", family)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(60)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private int reportCount() {
        return sql.queryForObject("SELECT COUNT(*) FROM reports WHERE round_id = ?", Integer.class, round);
    }

    private void receive(ObjectNode payload) {
        listener.receive(new Message(json.writeValueAsBytes(payload)));
    }

    private ObjectNode success(String source) {
        var root = envelope().put("status", "SUCCEEDED").put("model", "synthetic")
            .put("prompt_version", "test-v1").put("rubric_version", "experience-v1");
        var result = root.putObject("result").put("summary", "문제 해결의 순서를 설명했어요.");
        result.putArray("strengths").add("직접 한 행동을 말했어요.");
        var card = result.putArray("items").addObject().put("category", "VERBAL")
            .put("observation", "오류 재현 과정을 언급했어요.").put("explanation", "본인의 역할이 드러나요.")
            .put("suggestion", "테스트 결과를 덧붙여 보세요.");
        card.putArray("source_span_ids").add(source);
        card.putArray("source_event_ids");
        result.putArray("followup_candidates").addObject().put("text", "어떤 테스트를 작성했나요?")
            .put("rationale", "재현 절차를 더 구체화해요.").putArray("source_span_ids").add(source);
        var rubric = result.putArray("rubric");
        rubric.addObject().put("key", "OWN_ACTION").put("verdict", "MET").putArray("source_span_ids").add(source);
        rubric.addObject().put("key", "RESULT").put("verdict", "UNDETERMINED").putArray("source_span_ids");
        return root;
    }

    private ObjectNode envelope() {
        return json.createObjectNode().put("schema_version", 1).put("event_id", id()).put("job_id", job)
            .put("round_id", round).put("stage", "LLM_EVALUATE").put("input_revision", 1)
            .put("attempt", 1).put("lease_token", 21);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
