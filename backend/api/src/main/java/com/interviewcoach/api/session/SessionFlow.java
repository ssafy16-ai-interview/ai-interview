package com.interviewcoach.api.session;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class SessionFlow {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private static final Set<String> ANSWERED = Set.of("READY", "PARTIAL_READY", "FAILED");
    private final SessionFlowMapper flow;
    private final SessionMapper sessions;
    private final JsonMapper json;
    private final boolean mock;

    SessionFlow(SessionFlowMapper flow, SessionMapper sessions, JsonMapper json, Environment env) {
        this.flow = flow;
        this.sessions = sessions;
        this.json = json;
        this.mock = env.acceptsProfiles(Profiles.of("mock-interview"));
    }

    record Followup(boolean eligible, int used, int limit, int remaining, String reason,
                    String source_report_id, String question_preview) {}
    record Completed(String id, String status) {}
    private record Request(String kind, String parent, String report) {}

    @Transactional(readOnly = true)
    Followup preview(String user, String roundId) {
        var round = owned(user, roundId);
        var session = session(user, round.sessionId());
        return preview(round, session, flow.counts(session.id()));
    }

    @Transactional
    SessionService.RoundSummary add(String user, String id, String key, JsonNode body) {
        if (key == null || !KEY.matcher(key).matches()) throw problem(422, "INVALID_INPUT", "요청 키를 확인해 주세요.");
        Request input = request(body);
        lockUser(user);
        var session = session(user, id);
        String scope = "POST /api/v1/sessions/" + id + "/rounds";
        String hash = hash(json.writeValueAsString(input));
        var receipt = flow.receipt(user, scope, key);
        if (receipt != null) {
            if (!receipt.hash().equals(hash)) throw problem(409, "IDEMPOTENCY_CONFLICT", "같은 요청 키에 다른 정보가 들어 있어요.");
            return json.readValue(receipt.body(), SessionService.RoundSummary.class);
        }
        if (!"ACTIVE".equals(session.status())) throw problem(409, "INVALID_STATE", "면접이 이미 마무리됐어요.");
        if (sessions.activeSession(user) != null) throw problem(409, "ROUND_IN_PROGRESS", "진행 중인 답변을 먼저 마쳐 주세요.");
        var parent = owned(user, input.parent());
        if (!id.equals(parent.sessionId())) throw problem(404, "NOT_FOUND", "답변을 찾을 수 없어요.");
        var counts = flow.counts(id);
        String candidateId = null;
        String question = parent.question();
        boolean followup = "FOLLOWUP".equals(input.kind());
        if (followup) {
            var decision = preview(parent, session, counts);
            if (!decision.eligible()) throw problem(409, decision.reason(), "이 답변에서 꼬리질문을 시작할 수 없어요.");
            if (!decision.source_report_id().equals(input.report())) {
                throw problem(409, "REVISION_CONFLICT", "새 보고서가 있어요. 질문을 다시 확인해 주세요.");
            }
            var candidate = flow.candidate(parent.id());
            if (candidate == null || flow.useCandidate(candidate.id()) != 1) {
                throw problem(409, "CANDIDATE_USED", "이 꼬리질문은 이미 사용했어요.");
            }
            candidateId = candidate.id();
            question = candidate.question();
        } else {
            if (!ANSWERED.contains(parent.status())) throw problem(409, "INVALID_STATE", "답변을 마친 뒤 다시 답변할 수 있어요.");
            if (counts.retries() >= session.retryLimit()) {
                throw problem(409, "RETRY_LIMIT_REACHED", "이 면접의 다시 답변 횟수를 모두 사용했어요.");
            }
        }
        String newId = UUID.randomUUID().toString();
        int sequence = counts.sequence() + 1;
        String origin = followup ? parent.id() : null;
        String retry = followup ? null : parent.id();
        flow.addRound(newId, id, user, sequence, input.kind(), question, parent.category(), parent.rubric(),
            origin, retry, candidateId);
        var result = new SessionService.RoundSummary(newId, sequence, input.kind(), question, "CREATED", origin, retry);
        flow.deleteExpired(user, scope, key);
        flow.save(user, scope, key, hash, json.writeValueAsString(result));
        return result;
    }

    @Transactional
    Completed complete(String user, String id) {
        lockUser(user);
        var session = session(user, id);
        if ("COMPLETED".equals(session.status())) return new Completed(id, "COMPLETED");
        if (!"ACTIVE".equals(session.status())) throw problem(409, "INVALID_STATE", "진행 중인 면접만 마칠 수 있어요.");
        if (id.equals(sessions.activeSession(user))) {
            throw problem(409, "ROUND_IN_PROGRESS", "진행 중인 답변을 먼저 마쳐 주세요.");
        }
        if (sessions.rounds(id, user).stream().noneMatch(round -> ANSWERED.contains(round.status()))) {
            throw problem(409, "INVALID_STATE", "마친 답변이 없어요.");
        }
        flow.complete(id);
        return new Completed(id, "COMPLETED");
    }

    private Followup preview(SessionFlowMapper.Parent round, SessionFlowMapper.Session session, SessionFlowMapper.Counts counts) {
        int remaining = Math.max(0, session.followupLimit() - counts.followups());
        var candidate = flow.candidate(round.id());
        String reason = null;
        if (!"ACTIVE".equals(session.status())) reason = "INVALID_STATE";
        else if (remaining == 0) reason = "FOLLOWUP_LIMIT_REACHED";
        else if (round.sequence() != counts.sequence()) reason = "INVALID_STATE";
        else if (candidate == null) reason = "NO_CANDIDATE";
        else if (!("READY".equals(candidate.status()) || (mock && "mock-local".equals(candidate.model())))) {
            reason = "REPORT_NOT_READY";
        }
        return new Followup(reason == null, counts.followups(), session.followupLimit(), remaining, reason,
            reason == null ? candidate.reportId() : null, reason == null ? candidate.question() : null);
    }

    private SessionFlowMapper.Session session(String user, String id) {
        var session = validId(id) ? flow.session(id, user) : null;
        if (session == null) throw problem(404, "NOT_FOUND", "면접 기록을 찾을 수 없어요.");
        return session;
    }

    private SessionFlowMapper.Parent owned(String user, String id) {
        var parent = validId(id) ? flow.parent(id, user) : null;
        if (parent == null) throw problem(404, "NOT_FOUND", "답변을 찾을 수 없어요.");
        return parent;
    }

    private void lockUser(String user) {
        if (sessions.lockUser(user) == null) throw problem(401, "AUTH_REQUIRED", "다시 로그인해 주세요.");
    }

    private static Request request(JsonNode body) {
        if (body != null && body.isObject()) {
            String kind = body.path("kind").asString();
            if ("FOLLOWUP".equals(kind) && body.propertyNames().size() == 3) {
                String parent = body.path("parent_round_id").asString();
                String report = body.path("expected_report_id").asString();
                if (validId(parent) && validId(report)) return new Request(kind, parent, report);
            } else if ("RETRY".equals(kind) && body.propertyNames().size() == 2) {
                String retry = body.path("retry_of_round_id").asString();
                if (validId(retry)) return new Request(kind, retry, null);
            }
        }
        throw problem(422, "INVALID_INPUT", "다음 답변 요청 정보를 확인해 주세요.");
    }

    private static boolean validId(String raw) {
        if (raw == null || raw.length() != 36) return false;
        try {
            return UUID.fromString(raw).toString().equals(raw);
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static SessionService.Failure problem(int status, String code, String message) {
        return new SessionService.Failure(status, code, message, Map.of());
    }
}
