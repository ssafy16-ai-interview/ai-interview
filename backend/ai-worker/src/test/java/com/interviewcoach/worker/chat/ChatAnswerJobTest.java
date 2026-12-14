package com.interviewcoach.worker.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import reactor.core.publisher.Flux;

/**
 * MySQL(api Flyway 적용)에서 QUEUED 답변을 흘려 쓰고, 인용을 검증해 닫는지 본다. LLM 은 대본대로 흘리는 가짜다.
 * MYSQL_URL·MYSQL_USER·MYSQL_PASSWORD 가 없거나 스키마가 없으면 건너뛴다.
 */
class ChatAnswerJobTest {
    /** V8 씨앗 지식 "듣기 쉬운 답변 순서"의 첫 청크(게시됨). */
    private static final String GUIDE_CHUNK = "ca6056bf-c42e-5323-a4cb-a3fbab77b965";
    private final String user = id();
    private final String session = id();
    private final String round = id();
    private final String report = id();
    private final String feedback = id();
    private final String conversation = id();
    private JdbcTemplate sql;
    private TransactionTemplate tx;

    /** 대본을 조각마다 잠깐 쉬며 흘린다. 조각을 내보내기 직전 DB 에 쓰인 답을 기록해 중간 저장을 확인한다. */
    class ScriptedModel implements ChatModel {
        final List<String> pieces;
        final List<String> seen = new CopyOnWriteArrayList<>();
        Prompt prompt;

        ScriptedModel(String... pieces) {
            this.pieces = List.of(pieces);
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            this.prompt = prompt;
            return Flux.fromIterable(pieces).delayElements(Duration.ofMillis(400))
                .doOnNext(piece -> seen.add(content()))
                .map(piece -> new ChatResponse(List.of(new Generation(new AssistantMessage(piece)))));
        }
    }

    @BeforeEach
    void connect() {
        String url = System.getenv("MYSQL_URL");
        assumeTrue(url != null && System.getenv("MYSQL_USER") != null, "MySQL 환경이 없다");
        var source = new DriverManagerDataSource(url, System.getenv("MYSQL_USER"), System.getenv("MYSQL_PASSWORD"));
        var schema = new JdbcTemplate(source);
        assumeTrue(schema.queryForObject("""
            SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE() AND table_name = 'chat_messages'
            """, Integer.class) == 1, "api Flyway 가 적용되지 않은 DB 다");
        sql = schema;
        tx = new TransactionTemplate(new DataSourceTransactionManager(source));
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
            session, user);
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot, question_category,
                                rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', 'READY', '지원 동기를 말해 주세요.', 'MOTIVATION', JSON_OBJECT(), JSON_OBJECT(),
                    JSON_OBJECT(), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
            """, round, session, user);
        String transcript = id();
        sql.update("INSERT INTO transcript_revisions (id, round_id, status, source) VALUES (?, ?, 'OPEN', 'STT')", transcript, round);
        sql.update("UPDATE transcript_revisions SET status='FINAL', finalized_at=UTC_TIMESTAMP(6) WHERE id=?", transcript);
        sql.update("""
            INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status, summary,
                                 input_snapshot, model_version, prompt_version, rubric_version)
            VALUES (?, ?, ?, 1, 1, 'READY', '지원 동기의 결론이 답변 끝에 나왔어요.', JSON_OBJECT(), 'test-model', 'p1', 'v1')
            """, report, round, transcript);
        sql.update("""
            INSERT INTO feedback_items (id, report_id, category, observation, explanation, suggestion, priority)
            VALUES (?, ?, 'VERBAL', '결론이 늦게 나왔어요.', '첫 문장이 배경 설명이었어요.', '첫 문장에 지원 이유를 말해 보세요.', 1)
            """, feedback, report);
        sql.update("INSERT INTO chat_conversations (id, user_id, context_report_id, title) VALUES (?, ?, ?, '피드백 질문')",
            conversation, user, report);
    }

    @AfterEach
    void clean() {
        if (sql == null) return;
        sql.update("DELETE c FROM chat_citations c JOIN chat_messages m ON m.id=c.message_id WHERE m.conversation_id=?",
            conversation);
        sql.update("DELETE FROM chat_messages WHERE conversation_id=? AND role='ASSISTANT'", conversation);
        sql.update("DELETE FROM chat_messages WHERE conversation_id=?", conversation);
        sql.update("DELETE FROM chat_conversations WHERE id=?", conversation);
        sql.update("DELETE FROM feedback_items WHERE report_id=?", report);
        sql.update("DELETE FROM reports WHERE id=?", report);
        sql.update("DELETE FROM transcript_revisions WHERE round_id=?", round);
        sql.update("DELETE FROM rounds WHERE id=?", round);
        sql.update("DELETE FROM sessions WHERE id=?", session);
        sql.update("DELETE FROM users WHERE id=?", user);
    }

    @Test
    void streamsTheAnswerAndKeepsOnlyCitationsOfGivenMaterials() {
        var model = new ScriptedModel("첫 문장에 결론을 먼저 말하면 듣기 쉬워요 [3]. ",
            "이번 답변도 결론이 늦게 나왔어요 [2]. ", "없는 자료 [9]는 지워요.");
        var job = job(model);
        String answer = ask("결론을 어떻게 먼저 말하나요?");

        job.run();

        assertThat(model.seen).anyMatch(text -> text.contains("[3]") && !text.contains("[2]"));  // 중간 저장
        assertThat(model.prompt.getUserMessage().getText())
            .contains("[1] REPORT").contains("[2] FEEDBACK").contains("[3] KNOWLEDGE");
        var row = sql.queryForMap("SELECT status, content, response_mode, prompt_version FROM chat_messages WHERE id=?", answer);
        assertThat(row.get("status")).isEqualTo("COMPLETED");
        assertThat(row.get("response_mode")).isEqualTo("GROUNDED");
        assertThat(row.get("prompt_version")).isEqualTo(ChatAnswerJob.PROMPT_VERSION);
        assertThat((String) row.get("content")).isEqualTo(
            "첫 문장에 결론을 먼저 말하면 듣기 쉬워요 [1]. 이번 답변도 결론이 늦게 나왔어요 [2]. 없는 자료 는 지워요.");
        var citations = sql.queryForList("""
            SELECT ordinal_no, source_type, chunk_id, feedback_item_id FROM chat_citations WHERE message_id=? ORDER BY ordinal_no
            """, answer);
        assertThat(citations).hasSize(2);
        assertThat(citations.get(0).get("source_type")).isEqualTo("KNOWLEDGE");
        assertThat(citations.get(0).get("chunk_id")).isEqualTo(GUIDE_CHUNK);
        assertThat(citations.get(1).get("feedback_item_id")).isEqualTo(feedback);
    }

    @Test
    void answersWithoutVerifiedCitationBecomeNoEvidence() {
        var job = job(new ScriptedModel("근거 없음"));
        String answer = ask("내일 날씨 어때요?");

        job.run();

        var row = sql.queryForMap("SELECT status, content, response_mode FROM chat_messages WHERE id=?", answer);
        assertThat(row.get("response_mode")).isEqualTo("NO_EVIDENCE");
        assertThat(row.get("content")).isEqualTo(ChatAnswerJob.NO_EVIDENCE_MESSAGE);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM chat_citations WHERE message_id=?", Integer.class, answer)).isZero();
    }

    @Test
    void retriesTwiceThenFails() {
        ChatModel broken = new ScriptedModel() {
            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.error(new IllegalStateException("LLM 연결 실패"));
            }
        };
        var job = job(broken);
        String answer = ask("결론을 어떻게 먼저 말하나요?");

        for (int attempt = 1; attempt <= ChatAnswerJob.MAX_ATTEMPTS; attempt++) {
            job.run();
            if (attempt < ChatAnswerJob.MAX_ATTEMPTS) {
                assertThat(sql.queryForObject("SELECT status FROM chat_messages WHERE id=?", String.class, answer))
                    .isEqualTo("RETRY_WAIT");
                job.run();  // 기다리는 시간 전에는 다시 잡지 않는다
                assertThat(sql.queryForObject("SELECT attempt FROM chat_messages WHERE id=?", Integer.class, answer))
                    .isEqualTo(attempt);
                sql.update("UPDATE chat_messages SET next_attempt_at = UTC_TIMESTAMP(6) - INTERVAL 1 SECOND WHERE id=?", answer);
            }
        }

        var row = sql.queryForMap("SELECT status, content, error_code, attempt FROM chat_messages WHERE id=?", answer);
        assertThat(row.get("status")).isEqualTo("FAILED");
        assertThat(row.get("content")).isEqualTo(ChatAnswerJob.FAILED_MESSAGE);
        assertThat(row.get("error_code")).isEqualTo("IllegalStateException");
        assertThat(((Number) row.get("attempt")).intValue()).isEqualTo(3);
    }

    private ChatAnswerJob job(ChatModel model) {
        ChatAnswerJob.KnowledgeSearch guide = question -> List.of(new ChatAnswerJob.Material("KNOWLEDGE", GUIDE_CHUNK,
            "듣기 쉬운 답변 순서", "면접 답변은 처음 한두 문장에 핵심 답을 먼저 말한다."));
        return new ChatAnswerJob(sql, tx, model, guide, "test-model");
    }

    private String ask(String question) {
        String asked = id();
        String answer = id();
        sql.update("""
            INSERT INTO chat_messages (id, conversation_id, sequence_no, role, content, status, finished_at)
            VALUES (?, ?, 1, 'USER', ?, 'COMPLETED', UTC_TIMESTAMP(6))
            """, asked, conversation, question);
        sql.update("""
            INSERT INTO chat_messages (id, conversation_id, sequence_no, role, reply_to_message_id, content, status)
            VALUES (?, ?, 2, 'ASSISTANT', ?, '', 'QUEUED')
            """, answer, conversation, asked);
        return answer;
    }

    private String content() {
        return sql.queryForObject("""
            SELECT content FROM chat_messages WHERE conversation_id=? AND role='ASSISTANT'
            """, String.class, conversation);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
