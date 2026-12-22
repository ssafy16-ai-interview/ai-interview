package com.interviewcoach.api.report;

import com.interviewcoach.api.ApiResponses;
import com.interviewcoach.api.vision.NonverbalEvidence;
import com.interviewcoach.common.speech.SpeechMetrics;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@RestController
@RequestMapping("/api/v1/rounds")
class ReportController {
    private final ReportMapper store;
    private final JsonMapper json;
    private final NonverbalEvidence evidence;

    ReportController(ReportMapper store, JsonMapper json, NonverbalEvidence evidence) {
        this.store = store;
        this.json = json;
        this.evidence = evidence;
    }

    record RoundStatus(String round_id, String status, int input_revision, JsonNode stages,
                       List<Integer> missing_sequences, long elapsed_since_finish_ms, String report_id,
                       List<String> retryable_stages, String original_media_id) {}
    /** rubric_verdicts: 저장 때 검증한 항목별 판정({STRUCTURE: MET, ...}). 옛 보고서·비언어만 보고서는 null(C-47). */
    record Report(String report_id, String round_id, int version, int input_revision, String status,
                  String summary, JsonNode strengths, List<Card> items, JsonNode limitations, Versions versions,
                  List<ReportMapper.MetricComparison> metric_comparisons, JsonNode rubric_verdicts, List<Metric> metrics) {}
    /**
     * metrics: 이번 답변의 지표 값(C-52). status 는 MEASURED / NOT_MEASURABLE / FAILED 이고, 측정하지 못한 줄은
     * value·event_count 가 null 이다(관측 못 함 ≠ 0). 비언어 지표는 카드와 같은 관측 비율 기준
     * (NonverbalEvidence.observedEnough)에 못 미치면 NOT_MEASURABLE 로 내린다. 점수나 판정은 없다.
     */
    record Metric(String metric_key, String label, String unit, String status, java.math.BigDecimal value,
                  Integer event_count, int valid_duration_ms) {
        static Metric from(ReportMapper.Metric row) {
            boolean measured = "MEASURED".equals(row.status())
                && (row.coverage() == null || NonverbalEvidence.observedEnough(row.coverage().doubleValue()));
            String status = measured || !"MEASURED".equals(row.status()) ? row.status() : "NOT_MEASURABLE";
            return new Metric(row.metricKey(), row.label(), row.unit(), status, measured ? row.value() : null,
                measured && row.eventCount() != null ? row.eventCount().intValue() : null, row.validMs());
        }
    }
    /**
     * evidence: 비언어 카드는 감지 장면(BEHAVIOR), 언어 카드는 저장 때 검증한 근거 발화(TRANSCRIPT).
     * metric_key: 비언어 카드의 지표(GAZE_AWAY 등). 언어 카드·모르는 카드는 null.
     */
    record Card(String id, String category, String observation, String explanation, String suggestion,
                List<?> evidence, String metric_key) {}
    record TranscriptEvidence(String source_type, String span_id, int start_ms, int end_ms, String text) {}
    record Versions(String model, String prompt, String rubric) {}
    record Transcript(int revision, List<ReportMapper.Span> spans, SpeechSummary speech_metrics,
                      PreviousAnswerComparison previous_answer_comparison) {}
    /** rubric_version·rubric_verdicts: 이전 답변 보고서의 판정. 종합 점수는 같은 rubric_version 일 때만 비교한다(C-47). */
    record PreviousAnswerComparison(String session_id, int sequence_no, Instant ended_at, SpeechSummary speech_metrics,
                                    String rubric_version, JsonNode rubric_verdicts) {}
    record SpeechSummary(int speaking_ms, double syllables_per_min, int filler_count, int long_silence_count) {
        static SpeechSummary from(List<ReportMapper.Span> spans) {
            var metrics = SpeechMetrics.of(spans);
            if (metrics.syllablesPerMin() == null) return null;
            return new SpeechSummary(metrics.speakingMs(), metrics.syllablesPerMin(),
                metrics.fillerCount(), metrics.longSilences().size());
        }
    }

    @GetMapping("/{id}/status")
    ResponseEntity<ApiResponses.Success<RoundStatus>> status(@AuthenticationPrincipal Jwt jwt, @PathVariable String id) {
        var row = ownedRound(jwt, id);
        return ApiResponses.success(200, new RoundStatus(id, row.status(), row.revision(), json.readTree(row.stages()),
            List.of(), row.elapsed(), row.reportId(), row.languageRetryable() ? List.of("language") : List.of(),
            row.originalMediaId()));
    }

    @GetMapping("/{id}/report")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponses.Success<Report>> report(@AuthenticationPrincipal Jwt jwt,
        @PathVariable String id, @RequestParam(required = false) Integer version) {
        var row = ownedRound(jwt, id);
        if (version != null && version < 1) throw invalidQuery();
        var report = store.report(id, row.revision(), version);
        if (report == null) throw new Problem(409, "REPORT_NOT_READY", "분석 결과가 아직 준비되지 않았어요.");
        var scenes = report.observationRevision() != null && row.originalMediaId() != null
                && report.revision() == row.revision() && "READY".equals(report.status())
            ? evidence.scenesByMetric(id, report.observationRevision()) : Map.<String, NonverbalEvidence.Scene>of();
        var spoken = transcriptEvidence(id, report);
        var cards = store.cards(report.id()).stream().map(card -> {
            if ("VERBAL".equals(card.category())) {
                return new Card(card.id(), card.category(), card.observation(), card.explanation(), card.suggestion(),
                    spoken.getOrDefault(card.id(), List.of()), null);
            }
            var metric = "NONVERBAL".equals(card.category())
                ? NonverbalEvidence.metricOf(card.metricKey(), card.observation()) : null;
            var scene = metric == null ? null : scenes.get(metric);
            return new Card(card.id(), card.category(), card.observation(), card.explanation(), card.suggestion(),
                scene == null ? List.of() : List.of(scene), metric);
        }).toList();
        var limitations = json.readTree(report.limitations());
        // 영상 근거 제한은 감지 장면이 붙었을 때만 걷어낸다. 근거 발화는 영상이 아니다.
        boolean hasScenes = cards.stream().anyMatch(card -> card.evidence().stream()
            .anyMatch(NonverbalEvidence.Scene.class::isInstance));
        if (hasScenes && limitations.isArray()) {
            var flags = json.createArrayNode();
            for (var flag : limitations) if (!"VIDEO_EVIDENCE_UNAVAILABLE".equals(flag.asString())) flags.add(flag);
            limitations = flags;
        }
        return ApiResponses.success(200, new Report(report.id(), id, report.version(), report.revision(),
            report.status(), report.summary(), json.readTree(report.strengths()), cards,
            limitations, new Versions(report.model(), report.prompt(), report.rubric()), store.comparisons(report.id()),
            rubricVerdicts(report.snapshot()), store.metrics(report.id()).stream().map(Metric::from).toList()));
    }

    private JsonNode rubricVerdicts(String snapshot) {
        if (snapshot == null) return null;
        var verdicts = json.readTree(snapshot).path("rubric_verdicts");
        return verdicts.isObject() && !verdicts.isEmpty() ? verdicts : null;
    }

    /**
     * 언어 카드별 근거 발화. 저장 때(StoredAnalysisResultHandler) 전사에 있는지 검증한 span id 만 snapshot 에 남고,
     * 여기서도 이 라운드의 보고서 전사에 실제로 있는 구간만 붙인다. 시각은 LLM 이 아니라 전사 구간의 값이다.
     */
    private Map<String, List<TranscriptEvidence>> transcriptEvidence(String round, ReportMapper.Report report) {
        if (report.transcriptId() == null || report.snapshot() == null) return Map.of();
        var cited = json.readTree(report.snapshot()).path("verbal_source_span_ids");
        if (!cited.isObject() || cited.isEmpty()) return Map.of();
        Map<String, ReportMapper.Span> spans = new HashMap<>();
        for (var span : store.evidenceSpans(round, report.transcriptId())) spans.put(span.span_id(), span);
        Map<String, List<TranscriptEvidence>> byCard = new HashMap<>();
        for (String card : cited.propertyNames()) {
            var ids = new LinkedHashSet<String>();
            for (var source : cited.path(card)) if (source.isString()) ids.add(source.asString());
            var quoted = new ArrayList<ReportMapper.Span>();
            for (String span : ids) if (spans.containsKey(span)) quoted.add(spans.get(span));
            quoted.sort(Comparator.comparingInt(ReportMapper.Span::start_ms).thenComparingInt(ReportMapper.Span::sequence));
            byCard.put(card, quoted.stream().map(span -> new TranscriptEvidence("TRANSCRIPT", span.span_id(),
                span.start_ms(), span.end_ms(), span.text())).toList());
        }
        return byCard;
    }

    @GetMapping("/{id}/transcript")
    @Transactional(readOnly = true)
    public ResponseEntity<ApiResponses.Success<Transcript>> transcript(@AuthenticationPrincipal Jwt jwt,
        @PathVariable String id, @RequestParam(required = false) Integer revision) {
        var row = ownedRound(jwt, id);
        if (revision != null && revision < 1) throw invalidQuery();
        if (revision == null && row.reportId() == null) throw notFound();
        var transcript = revision == null ? store.reportTranscript(id, row.reportId()) : store.transcript(id, revision);
        if (transcript == null) throw notFound();
        var spans = store.spans(transcript.id());
        var metrics = SpeechSummary.from(spans);
        var previous = revision == null && metrics != null ? store.previousAnswer(id, jwt.getSubject()) : null;
        var previousMetrics = previous == null ? null : SpeechSummary.from(store.spans(previous.transcriptId()));
        var comparison = previousMetrics == null ? null : new PreviousAnswerComparison(previous.sessionId(),
            previous.sequence(), previous.endedAt().toInstant(ZoneOffset.UTC), previousMetrics,
            previous.rubricVersion(), rubricVerdicts(previous.snapshot()));
        return ApiResponses.success(200, new Transcript(transcript.revision(), spans, metrics, comparison));
    }

    private ReportMapper.Status ownedRound(Jwt jwt, String id) {
        if (id.length() != 36) throw notFound();
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw notFound();
        } catch (IllegalArgumentException invalidId) {
            throw notFound();
        }
        var round = store.status(id, jwt.getSubject());
        if (round == null) throw notFound();
        return round;
    }

    private static Problem notFound() {
        return new Problem(404, "NOT_FOUND", "면접 결과를 찾을 수 없어요.");
    }

    private static Problem invalidQuery() {
        return new Problem(400, "INVALID_QUERY", "조회 조건을 확인해 주세요.");
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    ResponseEntity<ApiResponses.Failure> invalidParameter() {
        return failure(invalidQuery());
    }

    @ExceptionHandler(Problem.class)
    ResponseEntity<ApiResponses.Failure> failure(Problem ex) {
        return ResponseEntity.status(ex.status).cacheControl(CacheControl.noStore())
            .body(ApiResponses.failure(ex.status, ex.code, ex.getMessage()));
    }

    private static final class Problem extends RuntimeException {
        private final int status;
        private final String code;

        private Problem(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }
}
