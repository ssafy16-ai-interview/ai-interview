package com.interviewcoach.api.preparation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;

class PostingAnalysisTest {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final String PNG = Base64.getEncoder().encodeToString(
        new byte[] {(byte) 0x89, 'P', 'N', 'G', 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d});

    final AtomicLong now = new AtomicLong(1_000_000);
    final Clock clock = new Clock() {
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return Instant.ofEpochMilli(now.get()); }
    };
    final List<Map<?, ?>> sent = new ArrayList<>();

    PostingAnalysis controller(byte[] reply, int perHour) {
        return controller(reply, perHour, user -> true);
    }

    PostingAnalysis controller(byte[] reply, int perHour, java.util.function.Predicate<String> consented) {
        return new PostingAnalysis(body -> {
            sent.add(JSON.readValue(body, Map.class));
            return reply;
        }, new PostingAnalysisLimits(perHour, 3, clock), consented, 35_000, clock);
    }

    @Test
    void refusesWithoutExternalLlmConsentAndSendsNothing() throws Exception {
        var controller = controller(ok(), 20, user -> !"u1".equals(user));

        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "모집: 백엔드 개발자"))),
            422, "CONSENT_REQUIRED");
        assertThat(sent).isEmpty();
        assertThat(controller.analyze(user("u2"), request(Map.of("posting_text", "모집: 백엔드 개발자")))
            .getStatusCode().value()).isEqualTo(200);
    }

    static Jwt user(String id) {
        return Jwt.withTokenValue("t").header("alg", "none").subject(id).build();
    }

    static MockHttpServletRequest request(Object body) {
        var request = new MockHttpServletRequest("POST", "/api/v1/preparation/posting-analysis");
        request.setContentType("application/json");
        request.setContent(JSON.writeValueAsBytes(body));
        return request;
    }

    static byte[] ok() {
        return JSON.writeValueAsBytes(Map.of("status", "OK", "posting_text", "", "roles", List.of("백엔드 개발자"),
            "role", "백엔드 개발자", "requirements", List.of("Java 개발 경험"),
            "questions", List.of(Map.of("question", "Java로 만든 API를 설명해 주세요.", "requirement", "Java 개발 경험",
                "evidence", "Java 개발 경험", "resume_evidence", "")),
            "model", "claude-haiku-4-5-20251001", "prompt_version", "posting-analysis-v1", "dropped_questions", 2));
    }

    @Test
    void forwardsCheckedInputWithADeadlineAndReturnsTheWorkerResult() throws Exception {
        var controller = controller(ok(), 20);

        var response = controller.analyze(user("u1"), request(Map.of("role", " 백엔드 개발자 ",
            "posting_text", "모집: 백엔드 개발자\n자격: Java 개발 경험", "resume_text", "", "images", List.of(PNG))));

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        var data = response.getBody().data();
        assertThat(data.role()).isEqualTo("백엔드 개발자");
        assertThat(data.questions()).singleElement().extracting(PostingAnalysis.Question::evidence).isEqualTo("Java 개발 경험");
        assertThat(data.model_version()).isEqualTo("claude-haiku-4-5-20251001");
        assertThat(data.review_status()).isEqualTo("OFF");
        assertThat(sent).singleElement().satisfies(body -> {
            assertThat(body.get("role")).isEqualTo("백엔드 개발자");
            assertThat(((Number) body.get("deadline_epoch_ms")).longValue()).isEqualTo(1_035_000);
            assertThat(body.get("images")).isEqualTo(List.of(PNG));
        });
    }

    @Test
    void rejectsBadInputBeforeSendingAnything() {
        var controller = controller(ok(), 20);
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", " "))), 422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "x".repeat(16_001)))),
            422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("images",
            List.of(Base64.getEncoder().encodeToString("GIF89a....".getBytes(StandardCharsets.US_ASCII)))))),
            422, "INVALID_IMAGE");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("images", List.of(PNG, PNG, PNG, PNG, PNG)))),
            422, "INVALID_INPUT");
        var text = new MockHttpServletRequest("POST", "/");
        text.setContentType("text/plain");
        text.setContent("x".getBytes());
        assertFailure(() -> controller.analyze(user("u1"), text), 415, "UNSUPPORTED_MEDIA_TYPE");
        var huge = request(Map.of("posting_text", "공고"));
        huge.setContent(new byte[PostingAnalysis.MAX_BODY_BYTES + 1]);
        assertFailure(() -> controller.analyze(user("u1"), huge), 413, "PAYLOAD_TOO_LARGE");
        assertThat(sent).isEmpty();
    }

    @Test
    void forwardsCompanyQuestionTypesAndCountAndAllowsCompanyAlone() throws Exception {
        var controller = controller(ok(), 20);
        controller.analyze(user("u1"), request(Map.of("company", " 가상전자 ", "role", "",
            "question_types", List.of("company", "pressure", "company"), "question_count", 8)));
        controller.analyze(user("u2"), request(Map.of("posting_text", "공고 본문")));

        Map<?, ?> first = sent.get(0);
        assertThat(first.get("company")).isEqualTo("가상전자");
        assertThat(first.get("question_types")).isEqualTo(List.of("company", "pressure"));
        assertThat(first.get("question_count")).isEqualTo(8);
        // 예전 화면처럼 유형·개수를 보내지 않으면 worker 가 직무 질문 3개로 다룬다
        assertThat(sent.get(1).get("question_types")).isNull();
        assertThat(sent.get(1).get("question_count")).isNull();
    }

    @Test
    void rejectsUnknownTypesBadCountsAndLongCompanyNames() {
        var controller = controller(ok(), 20);
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "공고",
            "question_types", List.of("job", "family")))), 422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "공고",
            "question_types", List.of()))), 422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "공고",
            "question_count", 9))), 422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "공고",
            "question_count", 0))), 422, "INVALID_INPUT");
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("company", "가".repeat(51)))),
            422, "INVALID_INPUT");
        assertThat(sent).isEmpty();
    }

    @Test
    void limitsCallsPerUserPerHour() throws Exception {
        var controller = controller(ok(), 2);
        controller.analyze(user("u1"), request(Map.of("posting_text", "공고 본문")));
        controller.analyze(user("u1"), request(Map.of("posting_text", "공고 본문")));
        assertFailure(() -> controller.analyze(user("u1"), request(Map.of("posting_text", "공고 본문"))), 429, "RATE_LIMITED");
        controller.analyze(user("u2"), request(Map.of("posting_text", "공고 본문")));
        now.addAndGet(3_600_000);
        controller.analyze(user("u1"), request(Map.of("posting_text", "공고 본문")));
        assertThat(sent).hasSize(4);
    }

    @Test
    void oneRunningAnalysisPerUserAndServerWide() {
        var limits = new PostingAnalysisLimits(20, 2, clock);
        assertThat(limits.acquire("a")).isNull();
        assertThat(limits.acquire("a")).isEqualTo(PostingAnalysisLimits.Denial.USER_BUSY);
        assertThat(limits.acquire("b")).isNull();
        assertThat(limits.acquire("c")).isEqualTo(PostingAnalysisLimits.Denial.SERVER_BUSY);
        limits.release("a");
        assertThat(limits.acquire("c")).isNull();
    }

    @Test
    void workerSilenceFailureAndAbsenceBecomeClearErrors() {
        assertFailure(() -> controller(null, 20).analyze(user("u1"), request(Map.of("posting_text", "공고"))),
            503, "ANALYSIS_TIMEOUT");
        byte[] failed = JSON.writeValueAsBytes(Map.of("status", "FAILED", "error_code", "LLM_FAILED"));
        assertFailure(() -> controller(failed, 20).analyze(user("u1"), request(Map.of("posting_text", "공고"))),
            502, "ANALYSIS_FAILED");
        byte[] badImage = JSON.writeValueAsBytes(Map.of("status", "FAILED", "error_code", "INVALID_IMAGE"));
        assertFailure(() -> controller(badImage, 20).analyze(user("u1"), request(Map.of("posting_text", "공고"))),
            422, "INVALID_IMAGE");
        var thrower = new PostingAnalysis(body -> { throw new IllegalStateException("broker down"); },
            new PostingAnalysisLimits(20, 3, clock), user -> true, 35_000, clock);
        assertFailure(() -> thrower.analyze(user("u1"), request(Map.of("posting_text", "공고"))), 503, "ANALYSIS_UNAVAILABLE");
        // 실패한 뒤에도 같은 사용자의 다음 요청이 막히지 않는다(동시 1건 자리를 돌려줬다)
        assertFailure(() -> thrower.analyze(user("u1"), request(Map.of("posting_text", "공고"))), 503, "ANALYSIS_UNAVAILABLE");
        var disabled = new PostingAnalysis(null, new PostingAnalysisLimits(20, 3, clock), user -> true, 35_000, clock);
        assertFailure(() -> disabled.analyze(user("u1"), request(Map.of("posting_text", "공고"))), 503, "ANALYSIS_UNAVAILABLE");
    }

    interface Call {
        void run() throws Exception;
    }

    static void assertFailure(Call call, int status, String code) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(PostingAnalysis.Failure.class, failure -> {
            assertThat(failure.status).isEqualTo(status);
            assertThat(failure.code).isEqualTo(code);
        });
    }
}
