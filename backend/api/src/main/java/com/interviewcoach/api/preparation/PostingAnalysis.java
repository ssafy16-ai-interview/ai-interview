package com.interviewcoach.api.preparation;

import com.interviewcoach.api.ApiResponses;
import com.interviewcoach.api.auth.ConsentVersions;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 면접 사전정보: 공고 이미지·글(+선택한 이력서 글, 회사 이름)을 ai-worker 의 LLM 으로 읽고 직무·요건과
 * 사용자가 고른 유형(자기소개·회사·직무·인성·압박)·개수(1~8)의 면접 질문을 받는다. 유형·개수를 보내지 않으면
 * 예전처럼 직무 질문 3개다.
 * <p>
 * 외부 언어 분석(EXTERNAL_LLM, {@link ConsentVersions#EXTERNAL_LLM}) 동의가 있는 계정만 쓴다. 화면은 공고를 처음
 * AI 로 읽기 전에 한 번 묻고 그 동의를 이 기록으로 남긴다(마이페이지에서 철회). 이미지·글은 RabbitMQ 메시지로만 넘기고
 * DB·파일·로그에 남기지 않는다. 요건·근거 문장이 공고에 있는지는 ai-worker 가 검증한 결과를 그대로 전한다.
 * 기능이 꺼져 있거나 worker 가 늦으면 503 을 돌려주고, 화면은 브라우저 OCR·규칙 추출로 돌아간다.
 */
@RestController
@RequestMapping("/api/v1/preparation")
class PostingAnalysis {
    static final int TEXT_LIMIT = 16_000;
    static final int ROLE_LIMIT = 80;
    static final int COMPANY_LIMIT = 50;
    /** ai-worker QuestionPlan.Type 과 같은 이름. */
    static final List<String> QUESTION_TYPES = List.of("intro", "company", "job", "personality", "pressure");
    static final int MIN_QUESTIONS = 1;
    /** 큰 공고 캡처(3조각)는 질문 3개에 21초가 걸렸다(docs/research). 모델 호출 제한 25초 안에 들도록 8개까지. */
    static final int MAX_QUESTIONS = 8;
    static final int MAX_IMAGES = 4;
    /** base64 글자 수. 디코드하면 약 6 MiB. 화면은 PNG 가 크면 JPEG 로 바꿔 보낸다. */
    static final int MAX_IMAGE_BASE64 = 8_000_000;
    static final int MAX_BODY_BYTES = 12 * 1024 * 1024;
    private static final Logger log = LoggerFactory.getLogger(PostingAnalysis.class);

    private final PostingAnalysisGateway gateway;
    private final PostingAnalysisLimits limits;
    /** user → 지금 정책 버전의 외부 언어 분석 동의가 최신 기록인지. */
    private final Predicate<String> consented;
    private final long timeoutMs;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder()
        .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    @Autowired
    PostingAnalysis(ObjectProvider<PostingAnalysisGateway> gateway, JdbcTemplate db,
                    @Value("${preparation.analysis.reply-timeout-ms:35000}") long timeoutMs,
                    @Value("${preparation.analysis.per-user-hourly:20}") int perUserHourly,
                    @Value("${preparation.analysis.max-concurrent:3}") int maxConcurrent) {
        this(gateway.getIfAvailable(), new PostingAnalysisLimits(perUserHourly, maxConcurrent, Clock.systemUTC()),
            user -> consented(db, user), timeoutMs, Clock.systemUTC());
    }

    PostingAnalysis(PostingAnalysisGateway gateway, PostingAnalysisLimits limits, Predicate<String> consented,
                    long timeoutMs, Clock clock) {
        this.gateway = gateway;
        this.consented = consented;
        this.limits = limits;
        this.timeoutMs = timeoutMs;
        this.clock = clock;
    }

    record Input(String role, String company, String posting_text, String resume_text, List<String> images,
                 List<String> question_types, Integer question_count) {}

    record WorkerRequest(String role, String posting_text, String resume_text, List<String> images,
                         long deadline_epoch_ms, String company, List<String> question_types,
                         Integer question_count) {}

    /** type: intro·company·job·personality·pressure. 직무(job) 질문만 requirement·evidence 가 반드시 있다. */
    record Question(String question, String requirement, String evidence, String resume_evidence, String type) {}

    record WorkerResult(String status, String error_code, String posting_text, List<String> roles, String role,
                        List<String> requirements, List<Question> questions, String model, String prompt_version,
                        String review_status) {}

    /**
     * review_status: REVIEWED(면접 코치 역할 검토로 골랐다), OFF(검토하지 않는 요청), SKIPPED·TIMEOUT·FAILED·INVALID
     * (검토를 못 해 코드 검사만 거쳤다). 화면이 검토 여부를 알린다.
     */
    record Analysis(String posting_text, List<String> roles, String role, List<String> requirements,
                    List<Question> questions, String model_version, String prompt_version, String review_status) {}

    static final class Failure extends RuntimeException {
        final int status;
        final String code;

        Failure(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    @PostMapping("/posting-analysis")
    ResponseEntity<ApiResponses.Success<Analysis>> analyze(@AuthenticationPrincipal Jwt jwt, HttpServletRequest request)
        throws IOException {
        if (gateway == null) throw unavailable();
        Input input = read(request);
        WorkerRequest checked = validate(input);
        String user = jwt.getSubject();
        if (!consented.test(user)) {
            throw new Failure(422, "CONSENT_REQUIRED", "외부 AI로 공고를 읽으려면 외부 언어 분석에 동의해 주세요.");
        }
        var denial = limits.acquire(user);
        if (denial != null) {
            throw switch (denial) {
                case USER_BUSY -> new Failure(429, "ANALYSIS_IN_PROGRESS", "앞서 요청한 분석이 끝난 뒤 다시 시도해 주세요.");
                case USER_HOURLY -> new Failure(429, "RATE_LIMITED", "AI 분석은 한 시간에 정해진 횟수까지 쓸 수 있어요. 잠시 뒤 다시 시도해 주세요.");
                case SERVER_BUSY -> new Failure(503, "ANALYSIS_BUSY", "지금 AI 분석 요청이 많아요. 잠시 뒤 다시 시도해 주세요.");
            };
        }
        long started = clock.millis();
        byte[] reply;
        try {
            reply = gateway.send(json.writeValueAsBytes(new WorkerRequest(checked.role(), checked.posting_text(),
                checked.resume_text(), checked.images(), started + timeoutMs, checked.company(),
                checked.question_types(), checked.question_count())));
        } catch (RuntimeException e) {
            log.warn("공고 분석 요청을 보내지 못했다 cause={}", e.getClass().getSimpleName());
            throw unavailable();
        } finally {
            limits.release(user);
        }
        if (reply == null) {
            log.info("공고 분석 응답 없음 ms={}", clock.millis() - started);
            throw new Failure(503, "ANALYSIS_TIMEOUT", "AI 분석이 늦어지고 있어요. 브라우저에서 읽은 결과를 확인해 주세요.");
        }
        WorkerResult result;
        try {
            result = json.readValue(reply, WorkerResult.class);
        } catch (RuntimeException e) {
            throw new Failure(502, "ANALYSIS_FAILED", "AI 분석 결과를 읽지 못했어요.");
        }
        if (!"OK".equals(result.status())) {
            log.info("공고 분석 실패 code={} ms={}", result.error_code(), clock.millis() - started);
            if ("INVALID_IMAGE".equals(result.error_code())) {
                throw new Failure(422, "INVALID_IMAGE", "이미지를 읽을 수 없어요. PNG·JPEG 공고 이미지를 다시 선택해 주세요.");
            }
            throw new Failure(502, "ANALYSIS_FAILED", "AI가 공고를 분석하지 못했어요.");
        }
        return ApiResponses.success(200, new Analysis(nullToEmpty(result.posting_text()), list(result.roles()),
            nullToEmpty(result.role()), list(result.requirements()), list(result.questions()), result.model(),
            result.prompt_version(), result.review_status() == null ? "OFF" : result.review_status()));

    }

    private static boolean consented(JdbcTemplate db, String user) {
        var latest = db.queryForList("""
            SELECT accepted AND policy_version=? FROM consent_records WHERE user_id=? AND purpose='EXTERNAL_LLM'
            ORDER BY recorded_at DESC,id DESC LIMIT 1
            """, Boolean.class, ConsentVersions.EXTERNAL_LLM, user);
        return !latest.isEmpty() && Boolean.TRUE.equals(latest.getFirst());
    }

    private Input read(HttpServletRequest request) throws IOException {
        String type = request.getContentType();
        if (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(type))) {
            throw new Failure(415, "UNSUPPORTED_MEDIA_TYPE", "요청 형식을 확인해 주세요.");
        }
        if (request.getContentLengthLong() > MAX_BODY_BYTES) throw tooLarge();
        // 길이 머리를 믿지 않고 상한만큼만 읽는다
        byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) throw tooLarge();
        try {
            Input input = json.readValue(bytes, Input.class);
            if (input == null) throw new Failure(400, "INVALID_JSON", "요청 형식을 확인해 주세요.");
            return input;
        } catch (RuntimeException e) {
            if (e instanceof Failure failure) throw failure;
            throw new Failure(400, "INVALID_JSON", "요청 형식을 확인해 주세요.");
        }
    }

    static WorkerRequest validate(Input input) {
        String role = nullToEmpty(input.role()).strip();
        String company = nullToEmpty(input.company()).strip();
        String posting = nullToEmpty(input.posting_text());
        String resume = nullToEmpty(input.resume_text());
        List<String> images = input.images() == null ? List.of() : input.images();
        if (role.length() > ROLE_LIMIT || posting.length() > TEXT_LIMIT || resume.length() > TEXT_LIMIT
            || posting.indexOf('\0') >= 0 || resume.indexOf('\0') >= 0) {
            throw new Failure(422, "INVALID_INPUT", "지원 직무는 80자, 공고·이력서는 16,000자 이하로 보내 주세요.");
        }
        if (company.length() > COMPANY_LIMIT || company.indexOf('\0') >= 0 || role.indexOf('\0') >= 0) {
            throw new Failure(422, "INVALID_INPUT", "회사 이름은 50자 이하로 보내 주세요.");
        }
        List<String> types = null;
        if (input.question_types() != null) {
            types = input.question_types().stream().distinct().toList();
            if (types.isEmpty() || !QUESTION_TYPES.containsAll(types)) {
                throw new Failure(422, "INVALID_INPUT", "질문 유형을 하나 이상 골라 주세요.");
            }
        }
        Integer count = input.question_count();
        if (count != null && (count < MIN_QUESTIONS || count > MAX_QUESTIONS)) {
            throw new Failure(422, "INVALID_INPUT", "질문 수는 1~8개로 골라 주세요.");
        }
        if (images.size() > MAX_IMAGES) throw new Failure(422, "INVALID_INPUT", "공고 이미지는 4장까지 보낼 수 있어요.");
        for (String image : images) {
            if (image == null || image.isEmpty() || image.length() > MAX_IMAGE_BASE64) throw tooLarge();
            byte[] head;
            try {
                head = Base64.getDecoder().decode(image.substring(0, Math.min(image.length(), 16)));
            } catch (IllegalArgumentException e) {
                throw new Failure(422, "INVALID_IMAGE", "이미지를 읽을 수 없어요. PNG·JPEG 공고 이미지를 다시 선택해 주세요.");
            }
            if (!png(head) && !jpeg(head)) {
                throw new Failure(422, "INVALID_IMAGE", "이미지를 읽을 수 없어요. PNG·JPEG 공고 이미지를 다시 선택해 주세요.");
            }
        }
        if (images.isEmpty() && posting.isBlank() && role.isEmpty() && company.isEmpty()) {
            throw new Failure(422, "INVALID_INPUT", "공고, 회사 이름, 지원 직무 중 하나는 넣어 주세요.");
        }
        return new WorkerRequest(role, posting, resume, images, 0, company, types, count);
    }

    private static boolean png(byte[] head) {
        return head.length >= 8 && (head[0] & 0xff) == 0x89 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G';
    }

    private static boolean jpeg(byte[] head) {
        return head.length >= 3 && (head[0] & 0xff) == 0xff && (head[1] & 0xff) == 0xd8 && (head[2] & 0xff) == 0xff;
    }

    private static Failure unavailable() {
        return new Failure(503, "ANALYSIS_UNAVAILABLE", "지금은 AI 분석을 쓸 수 없어요. 브라우저에서 읽은 결과를 확인해 주세요.");
    }

    private static Failure tooLarge() {
        return new Failure(413, "PAYLOAD_TOO_LARGE", "공고 이미지가 너무 커요. 이미지를 나눠 보내거나 본문을 붙여넣어 주세요.");
    }

    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }

    private static <T> List<T> list(List<T> list) {
        return list == null ? List.of() : list;
    }

    @ExceptionHandler(Failure.class)
    ResponseEntity<ApiResponses.Failure> failure(Failure error) {
        return ResponseEntity.status(error.status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(error.status, error.code, error.getMessage(), Map.of()));
    }
}
