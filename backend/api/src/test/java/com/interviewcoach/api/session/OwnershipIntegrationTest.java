package com.interviewcoach.api.session;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

// 다른 계정의 ID를 알아도 조회·변경·삭제할 수 없어야 한다(IDOR). 운영에는 두 번째 계정이 없어 여기서 전 엔드포인트를 확인한다.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class OwnershipIntegrationTest {
    private static final byte[] JWT_KEY = new SecureRandom().generateSeed(32);
    private static final String SECRET = "OWNER-SECRET";

    @Autowired JdbcTemplate sql;
    @LocalServerPort int port;
    private final HttpClient client = HttpClient.newHttpClient();
    private final String owner = id();
    private final String stranger = id();
    private final String session = id();
    private final String round = id();
    private final String media = id();
    private final String transcript = id();
    private final String report = id();
    private final String job = id();
    private final String conversation = id();
    private final String message = id();

    @DynamicPropertySource
    static void signingKey(DynamicPropertyRegistry properties) {
        properties.add("JWT_SIGNING_KEY", () -> Base64.getUrlEncoder().withoutPadding().encodeToString(JWT_KEY));
        // 서명 키가 없으면 입장권 발급이 소유권 검사 전에 503으로 끝나 검사를 확인할 수 없다.
        properties.add("VISION_TICKET_SECRET", () -> Base64.getEncoder().encodeToString(new SecureRandom().generateSeed(32)));
    }

    @AfterEach
    void cleanup() {
        for (String user : List.of(owner, stranger)) {
            sql.update("DELETE m FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id WHERE c.user_id=?", user);
            sql.update("DELETE FROM chat_conversations WHERE user_id=?", user);
            sql.update("DELETE FROM deletion_jobs WHERE user_id=?", user);
        }
        sql.update("DELETE FROM reports WHERE round_id=?", round);
        sql.update("DELETE FROM transcript_revisions WHERE round_id=?", round);
        sql.update("DELETE FROM media_assets WHERE round_id=?", round);
        sql.update("DELETE FROM rounds WHERE session_id=?", session);
        sql.update("DELETE FROM sessions WHERE id=?", session);
        sql.update("DELETE FROM consent_records WHERE user_id IN (?, ?)", owner, stranger);
        sql.update("DELETE FROM auth_token_families WHERE user_id IN (?, ?)", owner, stranger);
        sql.update("DELETE FROM users WHERE id IN (?, ?)", owner, stranger);
    }

    record Call(String method, String path, String body) {}

    @Test
    void anotherAccountCannotReadChangeOrDeleteTheOwnersInterview() throws Exception {
        String ownerToken = account(owner);
        String strangerToken = account(stranger);
        ownerData();
        assertThat(send(ownerToken, new Call("GET", "/sessions/" + session, null)).statusCode()).isEqualTo(200);
        assertThat(send(ownerToken, new Call("GET", "/chat/conversations/" + conversation + "/messages", null)).body())
            .contains(SECRET);
        var before = snapshot();

        var calls = List.of(
            new Call("GET", "/sessions/" + session, null),
            new Call("PATCH", "/sessions/" + session + "/notes", "{\"title\":\"x\",\"memo\":\"x\"}"),
            new Call("POST", "/sessions/" + session + "/complete", null),
            new Call("POST", "/sessions/" + session + "/rounds", "{\"kind\":\"RETRY\",\"retry_of_round_id\":\"" + round + "\"}"),
            new Call("DELETE", "/sessions/" + session, null),
            new Call("GET", "/deletion-jobs/" + job, null),
            new Call("GET", "/rounds/" + round + "/followup-status", null),
            new Call("POST", "/rounds/" + round + "/cancel", null),
            new Call("POST", "/rounds/" + round + "/start", "{}"),
            new Call("POST", "/rounds/" + round + "/end-capture", null),
            new Call("POST", "/rounds/" + round + "/uploads",
                "{\"kind\":\"ORIGINAL_VIDEO\",\"mime_type\":\"video/webm\",\"consent_version\":\"video-storage-gcs-v1\"}"),
            new Call("GET", "/uploads/" + media, null),
            new Call("POST", "/uploads/" + media + "/complete", "{\"expected_chunks\":1,\"duration_ms\":1000,\"manifest\":[]}"),
            new Call("GET", "/media/" + media + "/playback", null),
            new Call("GET", "/media/" + media + "/content", null),
            new Call("GET", "/rounds/" + round + "/status", null),
            new Call("GET", "/rounds/" + round + "/report", null),
            new Call("GET", "/rounds/" + round + "/transcript", null),
            new Call("POST", "/rounds/" + round + "/vision-ticket", null),
            new Call("POST", "/chat/conversations", "{\"context_report_id\":\"" + report + "\",\"title\":\"x\"}"),
            new Call("GET", "/chat/conversations/" + conversation + "/messages", null),
            new Call("POST", "/chat/conversations/" + conversation + "/messages", "{\"content\":\"x\"}"),
            new Call("GET", "/chat/messages/" + message, null),
            new Call("GET", "/chat/messages/" + message + "/citations", null));

        List<String> leaks = new ArrayList<>();
        for (var call : calls) {
            var response = send(strangerToken, call);
            int status = response.statusCode();
            // 401이면 인증 자체가 실패한 것이라 소유권 검사를 확인하지 못한 것이다.
            if (status == 401 || status < 400 || status >= 500 || response.body().contains(SECRET)) {
                leaks.add(call.method() + " " + call.path() + " -> " + status);
            }
        }
        var lists = List.of(send(strangerToken, new Call("GET", "/sessions", null)),
            send(strangerToken, new Call("GET", "/chat/conversations?context_report_id=" + report, null)));
        for (var list : lists) {
            if (list.statusCode() != 200 || list.body().contains(session) || list.body().contains(conversation)) {
                leaks.add("list " + list.uri().getPath() + " -> " + list.statusCode());
            }
        }

        assertThat(leaks).isEmpty();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void malformedRequestsGetTheirOwnStatusInsteadOfAccessDenied() throws Exception {
        String token = account(owner);
        ownerData();
        // 프레임워크 오류가 /error 로 넘어가면 denyAll 에 막혀 403 "접근할 수 없어요"가 되던 문제
        var missingParameter = send(token, new Call("GET", "/chat/conversations", null));
        assertThat(missingParameter.statusCode()).isEqualTo(400);
        assertThat(missingParameter.body()).contains("\"code\":\"INVALID_INPUT\"");
        var brokenJson = send(token, new Call("POST", "/rounds/" + round + "/uploads", "{"));
        assertThat(brokenJson.statusCode()).isEqualTo(400);
        assertThat(brokenJson.body()).contains("\"code\":\"INVALID_JSON\"");
        var wrongType = send(token, new Call("GET", "/rounds/" + round + "/report?version=abc", null));
        assertThat(wrongType.statusCode()).isEqualTo(400);
    }

    @Test
    void visionTicketCarriesExternalSttOnlyWithTheCurrentConsent() throws Exception {
        // 외부 전사 보정(AI-01 12차): 입장권 발급 때 계정 동의를 읽어 external_stt 를 싣는다. 실제 SQL 을 여기서 확인한다
        String token = account(owner);
        ownerData();
        sql.update("UPDATE rounds SET status='RECORDING' WHERE id=?", round);
        assertThat(ticketClaims(token)).doesNotContain("external_stt");

        String version = com.interviewcoach.api.auth.ConsentVersions.EXTERNAL_STT;
        var accepted = send(token, new Call("POST", "/consents",
            "{\"purpose\":\"EXTERNAL_STT\",\"policy_version\":\"" + version + "\",\"accepted\":true}"));
        assertThat(accepted.statusCode()).isEqualTo(201);
        assertThat(ticketClaims(token)).contains("\"external_stt\":true");

        assertThat(send(token, new Call("POST", "/consents",
            "{\"purpose\":\"EXTERNAL_STT\",\"policy_version\":\"" + version + "\",\"accepted\":false}")).statusCode())
            .isEqualTo(201);
        assertThat(ticketClaims(token)).doesNotContain("external_stt");

        // 설명 없이 받은 예전 버전(v2.0) 동의는 쓰지 않는다
        sql.update("""
            INSERT INTO consent_records(id,user_id,purpose,policy_version,accepted,recorded_at)
            VALUES(?,?,'EXTERNAL_STT','v2.0',TRUE,UTC_TIMESTAMP(6)+INTERVAL 1 SECOND)
            """, id(), owner);
        assertThat(ticketClaims(token)).doesNotContain("external_stt");
    }

    private String ticketClaims(String token) throws Exception {
        var response = send(token, new Call("POST", "/rounds/" + round + "/vision-ticket", null));
        assertThat(response.statusCode()).isEqualTo(200);
        var ticket = java.util.regex.Pattern.compile("\"ticket\":\"([^\".]+)\\.").matcher(response.body());
        assertThat(ticket.find()).isTrue();
        return new String(Base64.getUrlDecoder().decode(ticket.group(1)), java.nio.charset.StandardCharsets.UTF_8);
    }

    private void ownerData() {
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, owner);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot,
                question_category, rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', 'READY', ?, 'GENERAL', JSON_OBJECT(),
                CAST('{"mode":"LOCAL_PREVIEW","video":{"mime_type":"video/webm"}}' AS JSON),
                JSON_OBJECT(), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, round, session, owner, SECRET + " 질문");
        sql.update("""
            INSERT INTO media_assets(id,round_id,kind,mime_type,object_key,status,size_bytes,duration_ms,checksum)
            VALUES(?,?,'ORIGINAL_VIDEO','video/webm',?,'READY',10,1000,?)
            """, media, round, "originals/" + media + ".webm", "0".repeat(64));
        sql.update("""
            INSERT INTO transcript_revisions(id,round_id,status,source,model_version,finalized_at)
            VALUES(?,?,'FINAL','STT','test',UTC_TIMESTAMP(6))
            """, transcript, round);
        sql.update("""
            INSERT INTO reports(id,round_id,status,summary,input_snapshot,model_version,prompt_version,rubric_version)
            VALUES(?,?,'PARTIAL',?,JSON_OBJECT(),'test','test','test')
            """, report, round, SECRET + " 요약");
        sql.update("""
            INSERT INTO deletion_jobs(id,user_id,session_id,target_type,target_id,status,progress,next_attempt_at,
                finished_at,expires_at)
            VALUES(?,?,?,'SESSION',?,'SUCCEEDED',JSON_OBJECT(),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 1 DAY)
            """, job, owner, session, session);
        sql.update("INSERT INTO chat_conversations(id,user_id,context_report_id,title) VALUES(?,?,?,?)",
            conversation, owner, report, SECRET + " 대화");
        sql.update("""
            INSERT INTO chat_messages(id,conversation_id,sequence_no,role,content,status,finished_at)
            VALUES(?,?,1,'USER',?,'COMPLETED',UTC_TIMESTAMP(6))
            """, message, conversation, SECRET + " 메시지");
    }

    private List<Map<String, Object>> snapshot() {
        var rows = new ArrayList<Map<String, Object>>();
        rows.addAll(sql.queryForList("SELECT * FROM sessions WHERE id=?", session));
        rows.addAll(sql.queryForList("SELECT * FROM rounds WHERE session_id=? ORDER BY id", session));
        rows.addAll(sql.queryForList("SELECT id,status,object_key,expires_at,deleted_at FROM media_assets WHERE round_id=?", round));
        rows.addAll(sql.queryForList("SELECT id,status FROM deletion_jobs WHERE target_id=? ORDER BY id", session));
        rows.addAll(sql.queryForList("SELECT id,status,title FROM chat_conversations WHERE user_id=?", owner));
        rows.addAll(sql.queryForList("SELECT id,status,content FROM chat_messages WHERE conversation_id=?", conversation));
        rows.add(Map.of("stranger_rows", sql.queryForObject("""
            SELECT (SELECT COUNT(*) FROM sessions WHERE user_id=?)+(SELECT COUNT(*) FROM chat_conversations WHERE user_id=?)
            """, Long.class, stranger, stranger)));
        return rows;
    }

    private HttpResponse<String> send(String token, Call call) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1" + call.path()))
            .header("Authorization", "Bearer " + token)
            .header("Idempotency-Key", id());
        if (call.body() != null) request.header("Content-Type", "application/json");
        var body = call.body() == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(call.body());
        return client.send(request.method(call.method(), body).build(), HttpResponse.BodyHandlers.ofString());
    }

    private String account(String user) {
        String family = id();
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO auth_token_families (id, user_id, expires_at) VALUES (?, ?, UTC_TIMESTAMP(6) + INTERVAL 1 DAY)",
            family, user);
        var encoder = NimbusJwtEncoder.withSecretKey(new SecretKeySpec(JWT_KEY, "HmacSHA256")).build();
        var claims = JwtClaimsSet.builder().issuer("interview-api").subject(user).claim("sid", family)
            .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(120)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims)).getTokenValue();
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
