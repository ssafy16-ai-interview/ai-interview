package com.interviewcoach.api.vision;

import com.interviewcoach.api.analysis.EvaluationQueue;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * vision → api 내부 수신(contracts/openapi/internal.yaml). 관찰 배치는 후보(CANDIDATE)로만 저장하고,
 * 조각 STT 전사는 FINAL 판으로 저장한 뒤 영상이 저장돼 있으면 언어 평가 작업을 만든다.
 */
@Service
class InternalIntake {
    static final int MAX_MS = 300_000;
    static final int BATCH_WINDOW_MS = 10_000;
    private static final Set<String> CLOSED = Set.of("CREATED", "CANCELLED", "FAILED");

    record Accepted(int accepted_sequence, boolean duplicate) {}
    record Stored(String transcript_revision_id, boolean duplicate) {}

    static final class Rejected extends RuntimeException {
        final int status;
        final String code;

        Rejected(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    private final VisionMapper store;
    private final EvaluationQueue evaluations;
    private final JsonMapper json;

    InternalIntake(VisionMapper store, EvaluationQueue evaluations, JsonMapper json) {
        this.store = store;
        this.evaluations = evaluations;
        this.json = json;
    }

    @Transactional
    Accepted observations(String roundId, String raw) {
        JsonNode body = parse(raw);
        int revision = positive(body, "input_revision");
        String stream = uuid(body, "stream_id");
        int sequence = body.path("batch_sequence").isInt() ? body.path("batch_sequence").asInt() : -1;
        if (sequence < 0 || !body.path("events").isArray() || body.path("events").size() > 100
            || !body.path("quality").isArray()) {
            throw invalid("관찰 배치 형식이 잘못됐다");
        }
        lockCurrent(roundId, revision, true);

        String hash = sha256(raw);
        String existing = store.batchHash(roundId, stream, sequence);
        if (existing != null) {
            if (!existing.equals(hash)) throw new Rejected(409, "BATCH_CONFLICT", "같은 순번에 다른 내용");
            return new Accepted(sequence, true);
        }

        Map<String, String> metrics = store.metrics().stream()
            .collect(Collectors.toMap(VisionMapper.Metric::key, VisionMapper.Metric::id));
        validateEvents(body.path("events"), metrics);
        store.insertBatch(UUID.randomUUID().toString(), roundId, stream, sequence, revision, hash,
            "inline/" + roundId + "/" + stream + "/" + sequence);
        int index = 0;
        for (JsonNode event : body.path("events")) {
            int start = event.path("start_ms").asInt();
            int end = Math.max(event.path("end_ms").asInt(), start + 1);  // 한 프레임짜리도 길이 1ms 로 남긴다
            String model = event.path("rubric_version").isString() ? event.path("rubric_version").asString() : "nonverbal-v1";
            store.insertEvent(UUID.randomUUID().toString(), roundId, metrics.get(event.path("type").asString()),
                stream + ":" + sequence + ":" + index++, revision, start, end,
                json.writeValueAsString(event.path("measurements")), text(model, 100));
        }
        if (!body.path("quality").isEmpty()) {
            storeQuality(roundId, revision, body.path("quality"), metrics);
            store.markObserved(roundId);
        }
        return new Accepted(sequence, false);
    }

    @Transactional
    Stored transcript(String roundId, String raw) {
        JsonNode body = parse(raw);
        int revision = positive(body, "input_revision");
        String stream = uuid(body, "stream_id");
        String model = text(body.path("model_version").isString() ? body.path("model_version").asString() : null, 100);
        JsonNode spans = body.path("spans");
        if (!spans.isArray() || spans.size() > 1000) throw new Rejected(422, "INVALID_SPAN", "spans 형식");
        String id = UUID.nameUUIDFromBytes(("stt:" + roundId + ":" + stream).getBytes(StandardCharsets.UTF_8)).toString();
        // vision 이 MP4 를 다시 분석하면 같은 stream 의 전사를 다시 보낸다. 언어 실패로 FAILED 가 된 라운드라도
        // 이미 받은 전사의 재전송은 중복으로 받아야 vision 이 이어서 관측을 보낸다. 새 전사는 계속 거절한다.
        boolean resent = store.transcriptExists(id, roundId) > 0;
        lockCurrent(roundId, revision, resent);
        if (resent) return new Stored(id, true);
        int previousStart = 0;
        for (int i = 0; i < spans.size(); i++) {
            JsonNode span = spans.get(i);
            int start = span.path("start_ms").asInt(-1);
            int end = span.path("end_ms").asInt(-1);
            if (span.path("sequence").asInt(-1) != i || start < previousStart || end <= start || end > MAX_MS
                || !span.path("text").isString() || span.path("text").asString().isBlank()
                || span.path("text").asString().length() > 4000) {
                throw new Rejected(422, "INVALID_SPAN", "발화 " + i + " 의 순번·시각·문장이 잘못됐다");
            }
            previousStart = start;
        }
        store.openTranscript(id, roundId, model);
        for (JsonNode span : spans) {
            store.addSpan(UUID.randomUUID().toString(), id, span.path("sequence").asInt(),
                span.path("start_ms").asInt(), span.path("end_ms").asInt(), span.path("text").asString().strip());
        }
        store.finalizeTranscript(id);
        if (spans.isEmpty()) {
            store.markSilent(roundId);
        } else {
            evaluations.enqueueIfReady(roundId);  // 영상이 아직이면 영상 저장 때 다시 시도한다
        }
        return new Stored(id, false);
    }

    /**
     * 라운드가 FAILED 가 되는 것은 언어 평가 실패(결과 FAILED·기한 초과·발행 실패)뿐이다. 비언어 관측(과 이미 받은
     * 전사의 재전송)은 그 뒤에도 받아 비언어만의 READY 보고서를 만든다(NonverbalReports.assembleWithoutLanguage).
     */
    private void lockCurrent(String roundId, int revision, boolean acceptFailed) {
        var round = Ids.valid(roundId) ? store.lockRound(roundId) : null;
        if (round == null) throw new Rejected(404, "NOT_FOUND", "라운드가 없다");
        boolean closed = CLOSED.contains(round.status()) && !(acceptFailed && "FAILED".equals(round.status()));
        if (round.revision() != revision || closed) {
            throw new Rejected(409, "REVISION_CONFLICT", "최신 입력이 아니거나 끝난 라운드");
        }
    }

    private static void validateEvents(JsonNode events, Map<String, String> metrics) {
        int first = Integer.MAX_VALUE;
        int last = Integer.MIN_VALUE;
        for (JsonNode event : events) {
            if (!metrics.containsKey(event.path("type").asString("")) || !event.path("measurements").isObject()) {
                throw invalid("알 수 없는 행동이거나 measurements 가 없다");
            }
            int start = event.path("start_ms").asInt(-1);
            int end = event.path("end_ms").asInt(-1);
            if (!event.path("start_ms").isInt() || !event.path("end_ms").isInt()
                || start < 0 || end < start || start >= MAX_MS || end > MAX_MS) {
                throw new Rejected(422, "INVALID_TIME_RANGE", "이벤트 시각이 잘못됐다");
            }
            first = Math.min(first, start);
            last = Math.max(last, start);
        }
        if (!events.isEmpty() && last - first >= BATCH_WINDOW_MS) {
            throw new Rejected(422, "INVALID_TIME_RANGE", "배치 시간 범위가 10초를 넘는다");
        }
    }

    private void storeQuality(String roundId, int revision, JsonNode quality, Map<String, String> metrics) {
        int observedEnd = 0;
        for (JsonNode q : quality) {
            for (JsonNode interval : q.path("valid_intervals")) observedEnd = Math.max(observedEnd, interval.path(1).asInt());
        }
        for (JsonNode q : quality) {
            String metric = metrics.get(q.path("metric_key").asString(""));
            if (metric == null || !q.path("valid_intervals").isArray() || !q.path("quality_flags").isArray()
                || !q.path("effective_fps").isNumber() || q.path("effective_fps").asDouble() < 0) {
                throw invalid("품질 항목이 잘못됐다");
            }
            int duration = 0;
            for (JsonNode interval : q.path("valid_intervals")) {
                int a = interval.path(0).asInt(-1);
                int b = interval.path(1).asInt(-1);
                if (interval.size() != 2 || a < 0 || b < a || b > MAX_MS) {
                    throw new Rejected(422, "INVALID_TIME_RANGE", "유효 구간이 잘못됐다");
                }
                duration += b - a;
            }
            double coverage = observedEnd == 0 ? 0 : Math.min(1.0, (double) duration / observedEnd);
            store.upsertQuality(UUID.randomUUID().toString(), roundId, metric, revision, duration,
                json.writeValueAsString(q.path("valid_intervals")), Math.min(q.path("effective_fps").asDouble(), 9999),
                Math.round(coverage * 10_000) / 10_000.0, json.writeValueAsString(q.path("quality_flags")));
        }
    }

    private JsonNode parse(String raw) {
        JsonNode body;
        try {
            body = json.readTree(raw);
        } catch (RuntimeException e) {
            throw invalid("JSON 이 아니다");
        }
        if (body == null || !body.isObject() || !"1".equals(body.path("schema_version").asString(""))) {
            throw invalid("schema_version 1 이 아니다");
        }
        return body;
    }

    private static int positive(JsonNode body, String field) {
        if (!body.path(field).isInt() || body.path(field).asInt() < 1) throw invalid(field + " 가 잘못됐다");
        return body.path(field).asInt();
    }

    private static String uuid(JsonNode body, String field) {
        String value = body.path(field).asString("");
        if (!Ids.valid(value)) throw invalid(field + " 가 uuid 가 아니다");
        return value;
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank() || value.length() > max) throw invalid("문자열 값이 잘못됐다");
        return value;
    }

    private static Rejected invalid(String message) {
        return new Rejected(422, "INVALID_REQUEST", message);
    }

    private static String sha256(String raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
