package com.interviewcoach.api.chat;

import com.interviewcoach.api.ApiResponses;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/chat")
class ReportChat {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final String OWNED = """
        FROM chat_conversations c JOIN reports p ON p.id=c.context_report_id JOIN rounds r ON r.id=p.round_id
        JOIN sessions s ON s.id=r.session_id
        WHERE c.user_id=? AND c.status='ACTIVE' AND c.deleted_at IS NULL AND c.expires_at>UTC_TIMESTAMP(6)
          AND s.user_id=c.user_id AND s.deleted_at IS NULL AND s.expires_at>UTC_TIMESTAMP(6)
          AND s.status NOT IN ('DELETING','DELETED')
        """;
    private final JdbcTemplate db;
    private final JsonMapper json;
    private final ReportChatEvidence evidence;
    /** CHAT-01: 켜면 실제 보고서 답을 ai-worker 가 RAG·스트리밍으로 만든다(QUEUED 로 넣고 끝). 끄면 단어 검색 답을 바로 저장한다. */
    private final boolean workerAnswers;

    ReportChat(JdbcTemplate db, JsonMapper json, ReportChatEvidence evidence,
               @Value("${chat.answer.worker:false}") boolean workerAnswers) {
        this.db = db;
        this.json = json;
        this.evidence = evidence;
        this.workerAnswers = workerAnswers;
    }

    record Create(String context_report_id, String title) {}
    record Conversation(String id, String title, String context_report_id, String status) {}
    record Input(String content) {}
    record Message(String id, int sequence_no, String role, String content, String status, String response_mode,
                   String model_version) {}
    record Accepted(String user_message_id, String assistant_message_id, String status_url, String events_url) {}
    record Citation(String id, String source_type, String report_id, String excerpt, String title) {}
    record Page<T>(List<T> items, String next_cursor) {}
    record Receipt(String hash, String body) {}
    record ReportContext(String summary, String model) {}

    @GetMapping("/conversations")
    ResponseEntity<ApiResponses.Success<Page<Conversation>>> conversations(@AuthenticationPrincipal Jwt jwt,
        @RequestParam String context_report_id) {
        var report = validId(context_report_id);
        var rows = db.query("SELECT c.id,c.title,c.context_report_id,c.status " + OWNED
            + " AND p.id=? ORDER BY c.created_at DESC,c.id DESC LIMIT 1", (r, i) ->
                new Conversation(r.getString(1),r.getString(2),r.getString(3),r.getString(4)),
            jwt.getSubject(), report);
        return ApiResponses.success(200, new Page<>(rows, null));
    }

    @Transactional
    @PostMapping("/conversations")
    public ResponseEntity<ApiResponses.Success<Conversation>> create(@AuthenticationPrincipal Jwt jwt,
        @RequestHeader(name="Idempotency-Key", required=false) String key, @RequestBody Create input) {
        String user = jwt.getSubject();
        lock(user);
        consent(user);
        String report = validId(input.context_report_id());
        ownedReport(user, report);
        String title = input.title() == null || input.title().isBlank() ? "피드백 질문" : input.title().strip();
        if (title.codePointCount(0,title.length()) > 200) throw error(422,"INVALID_INPUT","대화 제목을 확인해 주세요.");
        String scope = "POST /api/v1/chat/conversations";
        String hash = hash(report + ":" + title);
        var cached = cached(user, scope, key, hash, Conversation.class);
        if (cached != null) return ApiResponses.success(201, cached);
        var current = conversations(jwt, report).getBody().data().items();
        Conversation result;
        if (current.isEmpty()) {
            String id = id();
            db.update("INSERT INTO chat_conversations(id,user_id,context_report_id,title) VALUES(?,?,?,?)", id,user,report,title);
            result = new Conversation(id, title, report, "ACTIVE");
        } else {
            result = current.getFirst();
        }
        receipt(user, scope, key, hash, result, 201);
        return ApiResponses.success(201, result);
    }

    @GetMapping("/conversations/{id}/messages")
    ResponseEntity<ApiResponses.Success<Page<Message>>> messages(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
        @RequestParam(defaultValue="0") int cursor) {
        if (cursor < 0) throw error(400,"INVALID_QUERY","조회 위치를 확인해 주세요.");
        String chat = conversation(jwt.getSubject(), id).id();
        var rows = db.query("""
            SELECT id,sequence_no,role,content,status,response_mode,model_version FROM chat_messages
            WHERE conversation_id=? AND sequence_no>? ORDER BY sequence_no LIMIT 101
            """, ReportChat::message, chat, cursor);
        var page = rows.stream().limit(100).toList();
        return ApiResponses.success(200, new Page<>(page, rows.size() > 100 ? Integer.toString(page.getLast().sequence_no()) : null));
    }

    @Transactional
    @PostMapping("/conversations/{id}/messages")
    public ResponseEntity<ApiResponses.Success<Accepted>> send(@AuthenticationPrincipal Jwt jwt, @PathVariable String id,
        @RequestHeader(name="Idempotency-Key", required=false) String key, @RequestBody Input input) {
        String user = jwt.getSubject();
        lock(user);
        consent(user);
        var chat = conversation(user, id);
        String question = input.content() == null ? "" : input.content().strip();
        if (question.isBlank() || question.codePointCount(0,question.length()) > 2000) {
            throw error(422,"INVALID_CONTENT","질문은 1~2,000자로 입력해 주세요.");
        }
        String scope = "POST /api/v1/chat/conversations/" + id + "/messages";
        String hash = hash(question);
        var cached = cached(user, scope, key, hash, Accepted.class);
        if (cached != null) return ApiResponses.success(202, cached);
        int seq = db.queryForObject("SELECT COALESCE(MAX(sequence_no),0) FROM chat_messages WHERE conversation_id=?", Integer.class, id);
        if (seq >= 100) throw error(429,"RATE_LIMITED","이 대화에서 보낼 수 있는 질문 수를 모두 사용했어요.");
        String userMessage = id();
        String assistant = id();
        String reportId = chat.context_report_id();
        var report = ownedReport(user, reportId);
        boolean queued = workerAnswers && !"mock-local".equals(report.model());
        db.update("""
            INSERT INTO chat_messages(id,conversation_id,sequence_no,role,content,status,finished_at)
            VALUES(?,?,?,'USER',?,'COMPLETED',UTC_TIMESTAMP(6))
            """, userMessage,id,seq+1,question);
        if (queued) {
            try {
                db.update("""
                    INSERT INTO chat_messages(id,conversation_id,sequence_no,role,reply_to_message_id,content,status)
                    VALUES(?,?,?,'ASSISTANT',?,'','QUEUED')
                    """, assistant,id,seq+2,userMessage);
            } catch (DuplicateKeyException e) {  // uq_h2_pending: 대화마다 만드는 중인 답은 하나다
                throw error(409,"CHAT_ANSWER_PENDING","앞 질문의 답변을 만드는 중이에요. 끝난 뒤 다시 보내 주세요.");
            }
            var result = new Accepted(userMessage, assistant, "/api/v1/chat/messages/" + assistant, null);
            receipt(user, scope, key, hash, result, 202);
            return ApiResponses.success(202, result);
        }
        var answer = "mock-local".equals(report.model()) ? mockAnswer(reportId, report.summary())
            : evidence.find(reportId, report.summary(), question);
        db.update("""
            INSERT INTO chat_messages(id,conversation_id,sequence_no,role,reply_to_message_id,content,status,
                response_mode,model_version,finished_at)
            VALUES(?,?,?,'ASSISTANT',?,?,'COMPLETED',?,?,UTC_TIMESTAMP(6))
            """, assistant,id,seq+2,userMessage,answer.text(),answer.mode(),answer.version());
        int ordinal = 0;
        for (var source : answer.sources()) {
            db.update("""
                INSERT INTO chat_citations(id,message_id,ordinal_no,source_type,chunk_id,report_id,feedback_item_id,excerpt)
                VALUES(?,?,?,?,?,?,?,?)
                """, id(),assistant,++ordinal,source.type(),source.type().equals("KNOWLEDGE") ? source.id() : null,
                source.type().equals("REPORT") ? source.id() : null,
                source.type().equals("FEEDBACK") ? source.id() : null,source.excerpt());
        }
        var result = new Accepted(userMessage, assistant, "/api/v1/chat/messages/" + assistant, null);
        receipt(user, scope, key, hash, result, 202);
        return ApiResponses.success(202, result);
    }

    @GetMapping("/messages/{id}")
    ResponseEntity<ApiResponses.Success<Message>> status(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        return ApiResponses.success(200, ownedMessage(jwt.getSubject(), id));
    }

    @GetMapping("/messages/{id}/citations")
    ResponseEntity<ApiResponses.Success<List<Citation>>> citations(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        var message = ownedMessage(jwt.getSubject(), id);
        var citations = db.query("""
            SELECT c.id,c.source_type,c.report_id,c.excerpt,
                COALESCE(k.section_title,f.observation,'보고서 요약') AS title
            FROM chat_citations c LEFT JOIN knowledge_chunks k ON k.id=c.chunk_id
            LEFT JOIN feedback_items f ON f.id=c.feedback_item_id
            WHERE c.message_id=? ORDER BY c.ordinal_no
            """, (r, n) -> new Citation(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getString(5)), message.id());
        return ApiResponses.success(200, citations);
    }

    private Message ownedMessage(String user, String id) {
        var rows = db.query("""
            SELECT m.id,m.sequence_no,m.role,m.content,m.status,m.response_mode,m.model_version
            FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id
            JOIN reports p ON p.id=c.context_report_id JOIN rounds r ON r.id=p.round_id JOIN sessions s ON s.id=r.session_id
            WHERE m.id=? AND c.user_id=? AND c.status='ACTIVE' AND c.deleted_at IS NULL
              AND c.expires_at>UTC_TIMESTAMP(6) AND s.user_id=c.user_id
              AND s.deleted_at IS NULL AND s.status NOT IN ('DELETING','DELETED') AND s.expires_at>UTC_TIMESTAMP(6)
            """, ReportChat::message, validId(id),user);
        if (rows.isEmpty()) throw missing();
        return rows.getFirst();
    }

    private static Message message(java.sql.ResultSet row, int index) throws java.sql.SQLException {
        return new Message(row.getString(1),row.getInt(2),row.getString(3),row.getString(4),row.getString(5),row.getString(6),
            row.getString(7));
    }

    private Conversation conversation(String user, String id) {
        var rows = db.query("SELECT c.id,c.title,c.context_report_id,c.status " + OWNED + " AND c.id=?",
            (r, n) -> new Conversation(r.getString(1),r.getString(2),r.getString(3),r.getString(4)), user,validId(id));
        if (rows.isEmpty()) throw missing();
        return rows.getFirst();
    }

    private ReportContext ownedReport(String user, String report) {
        var rows = db.query("""
            SELECT p.summary,p.model_version FROM reports p JOIN rounds r ON r.id=p.round_id JOIN sessions s ON s.id=r.session_id
            WHERE p.id=? AND s.user_id=? AND s.deleted_at IS NULL AND s.expires_at>UTC_TIMESTAMP(6)
                AND s.status NOT IN ('DELETING','DELETED')
            """, (r, n) -> new ReportContext(r.getString(1), r.getString(2)), report,user);
        if (rows.isEmpty()) throw missing();
        return rows.getFirst();
    }

    private static ReportChatEvidence.Answer mockAnswer(String report, String summary) {
        String excerpt = summary.substring(0, summary.offsetByCodePoints(0, Math.min(240, summary.codePointCount(0,summary.length()))));
        var source = new ReportChatEvidence.Source("REPORT", report, "보고서 요약", excerpt);
        return new ReportChatEvidence.Answer("모의 응답입니다. 저장된 보고서 요약을 함께 확인해 보세요. " + excerpt,
            "REPORT_ONLY", "mock-local", List.of(source));
    }

    private void lock(String user) {
        if (db.queryForList("SELECT id FROM users WHERE id=? AND status='ACTIVE' FOR UPDATE", String.class,user).isEmpty()) {
            throw error(401,"AUTH_REQUIRED","다시 로그인해 주세요.");
        }
    }

    private void consent(String user) {
        var latest = db.queryForList("""
            SELECT accepted AND policy_version='v2.0' FROM consent_records WHERE user_id=? AND purpose='CHAT_AI'
            ORDER BY recorded_at DESC,id DESC LIMIT 1
            """, Boolean.class, user);
        if (latest.isEmpty() || !Boolean.TRUE.equals(latest.getFirst())) {
            throw error(422,"CONSENT_REQUIRED","마이페이지에서 면접 보고서 기반 AI 응답에 동의해 주세요.");
        }
    }

    private <T> T cached(String user, String scope, String key, String hash, Class<T> type) {
        if (key == null || !KEY.matcher(key).matches()) throw error(422,"INVALID_INPUT","요청 키를 확인해 주세요.");
        var prior = db.query("""
            SELECT request_hash,response_body FROM idempotency_keys WHERE user_id=? AND request_scope=?
                AND idempotency_key=? AND status='COMPLETED' AND expires_at>UTC_TIMESTAMP(6)
            """, (r, n) -> new Receipt(r.getString(1),r.getString(2)),user,scope,key);
        if (prior.isEmpty()) return null;
        if (!prior.getFirst().hash().equals(hash)) throw error(409,"IDEMPOTENCY_CONFLICT","같은 요청 키에 다른 내용이 있어요.");
        return json.readValue(prior.getFirst().body(),type);
    }

    private void receipt(String user, String scope, String key, String hash, Object result, int status) {
        db.update("DELETE FROM idempotency_keys WHERE user_id=? AND request_scope=? AND idempotency_key=? AND expires_at<=UTC_TIMESTAMP(6)",
            user,scope,key);
        db.update("""
            INSERT INTO idempotency_keys(user_id,request_scope,idempotency_key,request_hash,status,
                response_status,response_body,created_at,expires_at)
            VALUES(?,?,?,?,'COMPLETED',?,?,UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)+INTERVAL 24 HOUR)
            """, user,scope,key,hash,status,json.writeValueAsString(result));
    }

    @ExceptionHandler(Problem.class)
    ResponseEntity<ApiResponses.Failure> failure(Problem problem) {
        return ResponseEntity.status(problem.status).body(ApiResponses.failure(problem.status,problem.code,problem.getMessage()));
    }

    private static Problem missing() { return error(404,"NOT_FOUND","해당 보고서나 대화를 찾을 수 없어요."); }
    private static Problem error(int status, String code, String message) { return new Problem(status,code,message); }
    private static String id() { return UUID.randomUUID().toString(); }

    private static String validId(String value) {
        try {
            if (value != null && value.length() == 36 && UUID.fromString(value).toString().equals(value)) return value;
        } catch (IllegalArgumentException malformed) { throw missing(); }
        throw missing();
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static final class Problem extends RuntimeException {
        private final int status;
        private final String code;

        private Problem(int status, String code, String text) {
            super(text);
            this.status = status;
            this.code = code;
        }
    }
}
