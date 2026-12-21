package com.interviewcoach.api.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * REPORT-01·FE-02: 언어 카드의 근거 발화(evidence)는 저장 때 검증한 전사 구간만, 전사의 시각으로, 시간순으로 붙는다.
 * 비언어 관측이 끝나 READY 판으로 옮겨도 같은 근거가 남고, 다른 사용자에게는 404 다.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class VerbalEvidenceReportTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private final String user = id();
    private final String otherUser = id();
    private final String session = id();
    private final String round = id();
    private final String job = id();
    private final String transcript = id();
    private final String first = id();
    private final String second = id();
    private final String uncited = id();

    @Autowired JdbcTemplate sql;
    @Autowired JsonMapper json;
    @Autowired AnalysisResultHandler handler;
    @LocalServerPort int port;
    private AnalysisResultListener listener;

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        String key = Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY);
        properties.add("JWT_SIGNING_KEY", () -> key);
    }

    @BeforeEach
    void seed() {
        listener = new AnalysisResultListener(json, handler);
        for (String owner : List.of(user, otherUser)) {
            sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", owner, owner);
        }
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot,
                                question_category, rubric_snapshot, capture_config, stage_status)
            VALUES (?, ?, ?, 1, 'ROOT', 'ANALYZING', '어떻게 문제를 해결했나요?',
                    'EXPERIENCE', JSON_OBJECT(), JSON_OBJECT(), JSON_OBJECT('language', 'RUNNING'))
            """, round, session, user);
        sql.update("INSERT INTO transcript_revisions (id, round_id, status, source) VALUES (?, ?, 'OPEN', 'STT')",
            transcript, round);
        span(first, 0, 1_200, 4_800, "쿼리 로그를 켜서 원인을 찾았습니다.");
        span(second, 1, 5_100, 9_000, "응답 시간이 0.3초로 줄었습니다.");
        span(uncited, 2, 9_400, 12_000, "이 일로 측정하는 습관이 생겼습니다.");
        sql.update("UPDATE transcript_revisions SET status = 'FINAL', finalized_at = UTC_TIMESTAMP(6) WHERE id = ?",
            transcript);
        sql.update("""
            INSERT INTO analysis_jobs (id, round_id, stage, status, attempt, lease_token, lease_owner,
                                       lease_expires_at, heartbeat_at, deadline_at, payload_ref)
            VALUES (?, ?, 'LLM_EVALUATE', 'RUNNING', 1, 7, 'test-worker',
                    UTC_TIMESTAMP(6) + INTERVAL 60 SECOND, UTC_TIMESTAMP(6),
                    UTC_TIMESTAMP(6) + INTERVAL 90 SECOND, JSON_OBJECT('transcript_revision_id', ?))
            """, job, round, transcript);
    }

    @AfterEach
    void clean() {
        sql.update("DELETE FROM processed_events WHERE round_id = ?", round);
        sql.update("""
            DELETE f FROM followup_sources f JOIN followup_candidates c ON f.candidate_id = c.id
            JOIN reports r ON c.report_id = r.id WHERE r.round_id = ?
            """, round);
        sql.update("DELETE c FROM followup_candidates c JOIN reports r ON c.report_id = r.id WHERE r.round_id = ?", round);
        sql.update("DELETE f FROM feedback_items f JOIN reports r ON f.report_id = r.id WHERE r.round_id = ?", round);
        sql.update("DELETE FROM analysis_jobs WHERE round_id = ?", round);
        sql.update("DELETE FROM reports WHERE round_id = ?", round);
        sql.update("DELETE FROM transcript_spans WHERE transcript_revision_id = ?", transcript);
        sql.update("DELETE FROM transcript_revisions WHERE round_id = ?", round);
        sql.update("DELETE FROM rounds WHERE id = ?", round);
        sql.update("DELETE FROM sessions WHERE id = ?", session);
        sql.update("DELETE FROM auth_token_families WHERE user_id IN (?, ?)", user, otherUser);
        sql.update("DELETE FROM users WHERE id IN (?, ?)", user, otherUser);
    }

    @Test
    void verbalCardsCarryOnlyTheirValidatedSpansInTimeOrderAndKeepThemOnTheReadyVersion() throws Exception {
        // 첫 카드는 나중 구간을 먼저, 같은 구간을 두 번 인용한다. 둘째 카드는 근거가 없다.
        receive(success(List.of(second, first, second), List.of()));
        String owner = token(user);
        String outsider = token(otherUser);
        try (HttpClient client = HttpClient.newHttpClient()) {
            var partial = report(client, owner);
            assertThat(partial.path("status").asString()).isEqualTo("PARTIAL");
            assertCitations(partial);
            // 근거 발화는 영상이 아니므로 영상 근거 제한을 걷어내지 않는다.
            assertThat(flags(partial)).contains("VIDEO_EVIDENCE_UNAVAILABLE");

            var transcriptSpans = json.readTree(get(client, "/rounds/" + round + "/transcript", owner).body())
                .path("data").path("spans");
            assertThat(transcriptSpans.get(1).path("span_id").asString()).isEqualTo(second);
            assertThat(transcriptSpans.get(1).path("start_ms").asInt()).isEqualTo(5_100);
            assertThat(transcriptSpans.get(1).path("end_ms").asInt()).isEqualTo(9_000);

            assertThat(get(client, "/rounds/" + round + "/report", outsider).statusCode()).isEqualTo(404);

            // 비언어 관측이 끝나면 NonverbalReports 가 카드 id 를 바꿔 READY 판을 새로 게시한다.
            sql.update("""
                UPDATE rounds SET stage_status = JSON_SET(stage_status, '$.nonverbal', 'OBSERVED')
                WHERE id = ? AND status = 'PARTIAL_READY'
                """, round);
            await().atMost(Duration.ofSeconds(10)).until(() -> sql.queryForObject(
                "SELECT COUNT(*) FROM reports WHERE round_id = ? AND status = 'READY'", Integer.class, round) == 1);
            var ready = report(client, owner);
            assertThat(ready.path("status").asString()).isEqualTo("READY");
            assertThat(verbal(ready).get(0).path("id").asString())
                .isNotEqualTo(verbal(partial).get(0).path("id").asString());
            assertCitations(ready);
            assertThat(get(client, "/rounds/" + round + "/report", outsider).statusCode()).isEqualTo(404);
        }
    }

    @Test
    void rejectsAVerbalCardCitingASpanOutsideTheAnalyzedTranscript() {
        assertThatThrownBy(() -> receive(success(List.of(first, id()), List.of())))
            .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM reports WHERE round_id = ?", Integer.class, round)).isZero();
    }

    private void assertCitations(JsonNode report) {
        var cards = verbal(report);
        assertThat(cards).hasSize(2);
        var evidence = cards.get(0).path("evidence");
        assertThat(evidence.size()).isEqualTo(2);
        assertThat(evidence.get(0).path("source_type").asString()).isEqualTo("TRANSCRIPT");
        assertThat(evidence.get(0).path("span_id").asString()).isEqualTo(first);
        assertThat(evidence.get(0).path("start_ms").asInt()).isEqualTo(1_200);
        assertThat(evidence.get(0).path("end_ms").asInt()).isEqualTo(4_800);
        assertThat(evidence.get(0).path("text").asString()).isEqualTo("쿼리 로그를 켜서 원인을 찾았습니다.");
        assertThat(evidence.get(1).path("span_id").asString()).isEqualTo(second);
        assertThat(evidence.toString()).doesNotContain(uncited);
        assertThat(cards.get(1).path("evidence").isArray()).isTrue();
        assertThat(cards.get(1).path("evidence").isEmpty()).isTrue();
    }

    private List<JsonNode> verbal(JsonNode report) {
        var cards = new ArrayList<JsonNode>();
        for (var card : report.path("items")) if ("VERBAL".equals(card.path("category").asString())) cards.add(card);
        return cards;
    }

    private List<String> flags(JsonNode report) {
        var flags = new ArrayList<String>();
        for (var flag : report.path("limitations")) flags.add(flag.asString());
        return flags;
    }

    private JsonNode report(HttpClient client, String token) throws Exception {
        var response = get(client, "/rounds/" + round + "/report", token);
        assertThat(response.statusCode()).isEqualTo(200);
        return json.readTree(response.body()).path("data");
    }

    private void span(String id, int sequence, int start, int end, String text) {
        sql.update("""
            INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text)
            VALUES (?, ?, ?, ?, ?, ?)
            """, id, transcript, sequence, start, end, text);
    }

    private HttpResponse<String> get(HttpClient client, String path, String token) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + path))
            .header("Authorization", "Bearer " + token).build();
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

    private void receive(ObjectNode payload) {
        listener.receive(new Message(json.writeValueAsBytes(payload)));
    }

    private ObjectNode success(List<String> firstSources, List<String> secondSources) {
        var root = json.createObjectNode().put("schema_version", 1).put("event_id", id()).put("job_id", job)
            .put("round_id", round).put("stage", "LLM_EVALUATE").put("input_revision", 1)
            .put("attempt", 1).put("lease_token", 7).put("status", "SUCCEEDED").put("model", "synthetic")
            .put("prompt_version", "test-v1").put("rubric_version", "experience-v1");
        var result = root.putObject("result").put("summary", "원인과 결과를 순서대로 말했어요.");
        result.putArray("strengths").add("원인을 찾은 방법을 말했어요.");
        var items = result.putArray("items");
        card(items.addObject(), "측정 방법이 빠져 있어요.", firstSources);
        card(items.addObject(), "배운 점이 짧아요.", secondSources);
        result.putArray("followup_candidates");
        return root;
    }

    private static void card(ObjectNode card, String observation, List<String> sources) {
        card.put("category", "VERBAL").put("observation", observation).put("explanation", "면접관이 이어서 물어요.")
            .put("suggestion", "한 문장 덧붙여 보세요.");
        var ids = card.putArray("source_span_ids");
        sources.forEach(ids::add);
        card.putArray("source_event_ids");
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
