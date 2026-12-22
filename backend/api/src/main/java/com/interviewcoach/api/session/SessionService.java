package com.interviewcoach.api.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class SessionService {
    private static final Set<String> INPUT_FIELDS = Set.of("question", "job_role", "answer_limit_sec", "prepared_question");
    private static final Set<String> PREPARED_FIELDS = Set.of("type", "requirement", "evidence");
    /** AI 면접 질문 유형(ai-worker QuestionType, frontend QUESTION_TYPES). */
    private static final Set<String> PREPARED_TYPES = Set.of("intro", "company", "job", "personality", "pressure");
    private static final int PREPARED_TEXT_LIMIT = 350;
    private static final Set<String> QUESTION_FIELDS = Set.of("source", "question_id", "text", "category");
    private static final Set<String> CATEGORIES = Set.of("GENERAL", "EXPERIENCE", "MOTIVATION", "TECHNICAL");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Set<String> CAPTURE_TYPES = Set.of("video/webm", "video/mp4");
    private static final String POLICY = "v2.0";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private final SessionMapper mapper;

    SessionService(SessionMapper mapper) { this.mapper = mapper; }

    record QuestionInput(String source, String id, String text, String category) {}
    /** AI가 공고로 만든 질문의 유형과 근거. 사전정보 화면이 보낸 것으로, 보고서·면접 기록에서 복습용으로만 보여 준다. */
    record PreparedQuestion(String type, String requirement, String evidence) {}
    record CreateInput(QuestionInput question, String jobRole, int answerLimit, PreparedQuestion prepared) {}
    record RoundSummary(String id, int sequence_no, String kind, String question_text, String status,
                        String parent_round_id, String retry_of_round_id) {}
    record SessionDetail(String id, String status, String job_role, int answer_limit_sec,
                         int followup_limit, long followup_used, int retry_limit, long retry_used,
                         String policy_version, String comparison_baseline_session_id, List<RoundSummary> rounds,
                         String title, String memo, AnswerDurationComparison answer_duration_comparison,
                         PreparedQuestion prepared_question) {}
    record AnswerDurationComparison(String previous_session_id, Instant previous_ended_at, int previous_duration_ms,
                                    int current_duration_ms) {}
    record Notes(String title, String memo) {}
    record Created(SessionDetail session, RoundSummary root_round) {}
    record Cancelled(String round_id, String status) {}
    record CaptureStarted(String round_id, String status, Instant started_at, int input_revision) {}
    record CaptureEnded(String round_id, String status, Instant started_at, Instant ended_at, int input_revision) {}

    @Transactional
    Created create(String user, String key, JsonNode body) {
        if (key == null || !KEY.matcher(key).matches()) throw fail(422, "INVALID_INPUT", "유효한 Idempotency-Key가 필요해요.");
        CreateInput input = parse(body);
        String hash = digest(input);
        lockUser(user);
        SessionMapper.Cached cached = mapper.findReceipt(user, key);
        if (cached != null) {
            if (!cached.hash().equals(hash)) throw fail(409, "IDEMPOTENCY_CONFLICT", "같은 요청 키에 다른 면접 정보가 들어 있어요.");
            return JSON.readValue(cached.body(), Created.class);
        }
        String active = mapper.activeSession(user);
        if (active != null) throw activeConflict(active);

        QuestionInput question = input.question();
        String text = question.text();
        String category = question.category();
        String rubric = "{}";
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("question_source", question.source());
        if (input.prepared() != null) {
            // 빈 값은 넣지 않는다(MySQL ->> 는 JSON null 을 문자열 "null"로 돌려준다)
            Map<String, String> prepared = new LinkedHashMap<>();
            prepared.put("type", input.prepared().type());
            if (input.prepared().requirement() != null) prepared.put("requirement", input.prepared().requirement());
            if (input.prepared().evidence() != null) prepared.put("evidence", input.prepared().evidence());
            settings.put("prepared_question", prepared);
        }
        if (question.id() != null) {
            SessionMapper.BankQuestion bank = mapper.findQuestion(question.id());
            if (bank == null) throw fail(422, "INVALID_INPUT", "현재 선택할 수 없는 예시 질문이에요.");
            text = bank.text();
            category = bank.category();
            rubric = bank.rubric();
            settings.put("question_version", bank.version());
        }
        String previous = mapper.latestCompleted(user);
        if (previous != null) settings.put("comparison_baseline_session_id", previous);
        String sessionId = UUID.randomUUID().toString();
        String rootId = UUID.randomUUID().toString();
        mapper.insertSession(sessionId, user, input.jobRole(), input.answerLimit(), JSON.writeValueAsString(settings), POLICY);
        try {
            mapper.insertRoot(rootId, sessionId, user, question.id(), text, category, rubric);
        } catch (DuplicateKeyException ex) {
            String conflicting = mapper.activeSession(user);
            if (conflicting != null) throw activeConflict(conflicting);
            throw ex;
        }
        if (previous != null) mapper.freezeBaselines(sessionId, previous, user);
        SessionDetail session = detail(user, sessionId);
        Created created = new Created(session, session.rounds().getFirst());
        mapper.deleteExpiredReceipt(user, key);
        mapper.saveReceipt(user, key, hash, JSON.writeValueAsString(created));
        return created;
    }

    @Transactional(readOnly = true)
    SessionDetail detail(String user, String id) {
        if (!isUuid(id)) throw notFound();
        SessionMapper.SessionRow session = mapper.findSession(id, user);
        if (session == null) throw notFound();
        List<RoundSummary> rounds = mapper.rounds(id, user).stream()
            .map(r -> new RoundSummary(r.id(), r.sequence(), r.kind(), r.question(), r.status(), r.parentId(), r.retryId())).toList();
        long followups = rounds.stream().filter(r -> r.kind().equals("FOLLOWUP")).count();
        long retries = rounds.stream().filter(r -> r.kind().equals("RETRY")).count();
        var previous = "COMPLETED".equals(session.status()) ? mapper.durationComparison(id, user) : null;
        var comparison = previous == null ? null : new AnswerDurationComparison(previous.previousSessionId(),
            previous.previousEndedAt().toInstant(ZoneOffset.UTC), previous.previousMs(), previous.currentMs());
        return new SessionDetail(id, session.status(), session.role(), session.seconds(), session.followupLimit(), followups,
            session.retryLimit(), retries, session.policy(), session.baselineSession(), rounds, session.title(), session.memo(), comparison,
            session.preparedType() == null ? null
                : new PreparedQuestion(session.preparedType(), session.preparedRequirement(), session.preparedEvidence()));
    }

    @Transactional
    Notes updateNotes(String user, String id, JsonNode body) {
        if (!isUuid(id)) throw notFound();
        onlyFields(body, Set.of("title", "memo"));
        if (!body.path("title").isString() || !body.path("memo").isString()) {
            throw fail(422, "INVALID_INPUT", "제목과 메모를 확인해 주세요.");
        }
        String title = body.path("title").asString().strip();
        String memo = body.path("memo").asString().strip();
        if (title.codePointCount(0, title.length()) > 100 || memo.codePointCount(0, memo.length()) > 2000) {
            throw fail(422, "INVALID_INPUT", "제목은 100자, 메모는 2,000자까지 쓸 수 있어요.");
        }
        lockUser(user);
        if (mapper.findSession(id, user) == null) throw notFound();
        mapper.saveNotes(id, user, title, memo);
        return new Notes(title, memo);
    }

    @Transactional
    CaptureStarted startCapture(String user, String roundId, JsonNode input) {
        var round = ownedRoundForUpdate(user, roundId);
        requireActive(round);
        onlyFields(input, Set.of("video", "restart"));
        var video = input.path("video");
        onlyFields(video, Set.of("mime_type"));
        String mime = optionalText(video, "mime_type");
        if (mime == null || !CAPTURE_TYPES.contains(mime)) {
            throw fail(422, "UNSUPPORTED_CAPTURE", "이 녹화 형식은 지원하지 않아요.");
        }
        var restart = input.path("restart");
        if (!restart.isMissingNode() && !restart.isBoolean()) {
            throw fail(422, "INVALID_INPUT", "다시 녹화 여부를 확인해 주세요.");
        }
        if ("CREATED".equals(round.status())) {
            mapper.startRootCapture(roundId, mime);
            round = mapper.lockOwnedRound(roundId, user);
        } else if (restart.asBoolean(false) && "RECORDING".equals(round.status()) && round.localCapture()) {
            // 녹화 중에 화면을 떠났다가 같은 질문을 처음부터 다시 녹화한다(C-53). 입력 버전을 올려 이전 시도의 관측은
            // 보고서에서 빠지고(버전으로 거른다) 늦게 도착한 이전 결과는 vision 수신에서 거절된다. 전사는 버전으로
            // 거르지 않으므로 이전 시도에서 이미 받은 것을 지운다. 녹화 중인 라운드라 보고서·평가 작업은 아직 없다.
            mapper.deleteTranscriptSpans(roundId);
            mapper.deleteTranscripts(roundId);
            mapper.restartRootCapture(roundId, mime);
            round = mapper.lockOwnedRound(roundId, user);
        } else if (!"RECORDING".equals(round.status()) || !round.localCapture() || !mime.equals(round.mimeType())) {
            throw fail(409, "INVALID_STATE", "이 질문의 촬영을 시작할 수 없어요.");
        }
        return new CaptureStarted(roundId, round.status(), round.startedAt().toInstant(ZoneOffset.UTC), round.revision());
    }

    @Transactional
    CaptureEnded endCapture(String user, String roundId) {
        var round = ownedRoundForUpdate(user, roundId);
        requireActive(round);
        if (!round.localCapture()) throw fail(409, "INVALID_STATE", "시작된 로컬 촬영이 없어요.");
        if ("RECORDING".equals(round.status())) {
            mapper.endRootCapture(roundId);
            round = mapper.lockOwnedRound(roundId, user);
        } else if (!"FINALIZING".equals(round.status())) {
            throw fail(409, "INVALID_STATE", "이 질문의 촬영을 종료할 수 없어요.");
        }
        return new CaptureEnded(roundId, round.status(), round.startedAt().toInstant(ZoneOffset.UTC),
            round.endedAt().toInstant(ZoneOffset.UTC), round.revision());
    }

    @Transactional
    Cancelled cancel(String user, String roundId) {
        var round = ownedRoundForUpdate(user, roundId);
        if ("CANCELLED".equals(round.status())) {
            return new Cancelled(roundId, "CANCELLED");
        }
        requireActive(round);
        boolean localInProgress = round.localCapture() && Set.of("RECORDING", "FINALIZING").contains(round.status());
        if (!"CREATED".equals(round.status()) && !localInProgress) {
            throw fail(409, "INVALID_STATE", "현재 단계의 면접은 취소할 수 없어요.");
        }
        if (mapper.cancelRoot(roundId) != 1
            || ("ROOT".equals(round.kind()) && mapper.cancelSession(round.sessionId()) != 1)) {
            throw fail(409, "INVALID_STATE", "면접 상태가 바뀌었어요. 다시 확인해 주세요.");
        }
        return new Cancelled(roundId, "CANCELLED");
    }

    private SessionMapper.OwnedRound ownedRoundForUpdate(String user, String roundId) {
        if (!isUuid(roundId)) throw notFound();
        lockUser(user);
        var round = mapper.lockOwnedRound(roundId, user);
        if (round == null) throw notFound();
        return round;
    }

    private static void requireActive(SessionMapper.OwnedRound round) {
        if (!"ACTIVE".equals(round.sessionStatus())) {
            throw fail(409, "INVALID_STATE", "진행 중인 면접에서만 할 수 있어요.");
        }
    }

    private void lockUser(String user) {
        if (mapper.lockUser(user) == null) throw fail(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
    }

    static CreateInput parse(JsonNode body) {
        onlyFields(body, INPUT_FIELDS);
        JsonNode question = body.path("question");
        onlyFields(question, QUESTION_FIELDS);
        String role = optionalText(body, "job_role");
        String source = requiredText(question, "source");
        var seconds = body.path("answer_limit_sec");
        if (!seconds.isIntegralNumber() || !seconds.canConvertToInt() || seconds.intValue() < 30 || seconds.intValue() > 300) {
            throw fail(422, "INVALID_INPUT", "답변 시간은 30~300초로 설정해 주세요.");
        }
        if (role != null && role.codePointCount(0, role.length()) > 100) {
            throw fail(422, "INVALID_INPUT", "직무는 100자 이하로 입력해 주세요.");
        }
        QuestionInput request = switch (source) {
            case "CUSTOM" -> {
                forbidden(question, "question_id");
                String text = requiredText(question, "text");
                String category = requiredText(question, "category");
                if (text.codePointCount(0, text.length()) > 2000 || !CATEGORIES.contains(category)) {
                    throw fail(422, "INVALID_INPUT", "질문 길이 또는 질문 분류를 확인해 주세요.");
                }
                yield new QuestionInput(source, null, text, category);
            }
            case "BANK" -> {
                forbidden(question, "text");
                forbidden(question, "category");
                String id = requiredText(question, "question_id");
                if (!isUuid(id)) throw fail(422, "INVALID_INPUT", "예시 질문 식별자가 올바르지 않아요.");
                yield new QuestionInput(source, id, null, null);
            }
            default -> throw fail(422, "INVALID_INPUT", "질문 입력 방식을 확인해 주세요.");
        };
        return new CreateInput(request, role, seconds.intValue(), prepared(body.path("prepared_question"), source));
    }

    /** 선택 항목. 직접 입력(CUSTOM) 질문에만 붙고, 유형은 허용 값, 요건·근거는 350자 이하여야 한다. */
    private static PreparedQuestion prepared(JsonNode node, String source) {
        if (node.isMissingNode() || node.isNull()) return null;
        if (!"CUSTOM".equals(source)) throw fail(422, "INVALID_FIELD", "선택한 질문 방식에서 허용되지 않는 항목이에요.");
        onlyFields(node, PREPARED_FIELDS);
        String type = requiredText(node, "type");
        String requirement = optionalText(node, "requirement");
        String evidence = optionalText(node, "evidence");
        if (!PREPARED_TYPES.contains(type) || tooLong(requirement) || tooLong(evidence)) {
            throw fail(422, "INVALID_INPUT", "준비한 질문의 유형이나 근거를 확인해 주세요.");
        }
        return new PreparedQuestion(type, requirement, evidence);
    }

    private static boolean tooLong(String value) {
        return value != null && value.codePointCount(0, value.length()) > PREPARED_TEXT_LIMIT;
    }

    private static void onlyFields(JsonNode node, Set<String> allowed) {
        if (node == null || !node.isObject()) throw fail(422, "INVALID_INPUT", "면접 설정을 확인해 주세요.");
        if (!allowed.containsAll(node.propertyNames())) throw fail(422, "INVALID_FIELD", "허용되지 않은 면접 설정 항목이에요.");
    }

    private static void forbidden(JsonNode node, String name) {
        if (node.has(name)) throw fail(422, "INVALID_FIELD", "선택한 질문 방식에서 허용되지 않는 항목이에요.");
    }

    private static String optionalText(JsonNode body, String name) {
        var node = body.path(name);
        if (node.isMissingNode() || node.isNull()) return null;
        if (!node.isTextual()) throw fail(422, "INVALID_INPUT", "면접 입력 형식을 확인해 주세요.");
        String value = node.stringValue().strip();
        return value.isEmpty() ? null : value;
    }

    private static String requiredText(JsonNode body, String name) {
        String value = optionalText(body, name);
        if (value == null) throw fail(422, "INVALID_INPUT", "질문 입력을 확인해 주세요.");
        return value;
    }

    private static String digest(CreateInput input) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(JSON.writeValueAsString(input).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static boolean isUuid(String value) {
        if (value == null || value.length() != 36) return false;
        try {
            return UUID.fromString(value).toString().equals(value);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static Failure notFound() { return fail(404, "NOT_FOUND", "면접 기록을 찾을 수 없어요."); }

    private static Failure activeConflict(String session) {
        return new Failure(409, "ROUND_IN_PROGRESS", "이미 진행 중인 면접이 있어요.", Map.of("session_id", session));
    }

    private static Failure fail(int status, String code, String message) {
        return new Failure(status, code, message, Map.of());
    }

    static final class Failure extends RuntimeException {
        final int status;
        final String code;
        final Map<String, Object> details;

        Failure(int status, String code, String message, Map<String, Object> details) {
            super(message);
            this.status = status;
            this.code = code;
            this.details = details;
        }
    }
}
