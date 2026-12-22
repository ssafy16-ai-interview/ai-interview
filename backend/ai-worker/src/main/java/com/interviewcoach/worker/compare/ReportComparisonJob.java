package com.interviewcoach.worker.compare;

import com.interviewcoach.common.speech.SpeechMetrics;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * COMPARE-01: READY 보고서의 말하기·비언어 지표를 report_metrics 에 남기고, 같은 사용자가 같은 질문에 답한
 * 직전 보고서와 지표별로 비교해 feedback_baselines·feedback_comparisons 에 남긴다.
 * <p>
 * 보고서는 고칠 수 없지만 지표 줄은 별도 표라 게시 뒤에 붙인다. 지표 정의가 검증되기 전(UNVALIDATED)이라
 * 비교 결과는 방향 판정 없이 PENDING_CRITERIA 다(FeedbackComparator, tr_comparison_insert).
 */
public class ReportComparisonJob {
    private static final Logger log = LoggerFactory.getLogger(ReportComparisonJob.class);
    private static final List<String> VERSIONS = List.of(NonverbalReportMetrics.VERSION, SpeechReportMetrics.VERSION);

    record Definition(String id, String unit, MetricDefinition rule) {}

    private record Target(String reportId, String roundId, String userId, String question, String transcriptId,
                          Integer observationRevision, java.sql.Timestamp endedAt) {}

    private record Row(String metricKey, String version, String status, BigDecimal value, BigDecimal numerator,
                       BigDecimal denominator, int validMs, List<String> reasons, String qualityId) {

        ReportMetric toMetric() {
            return new ReportMetric(metricKey, version, ReportMetric.Status.valueOf(status),
                value == null ? null : value.doubleValue(), numerator == null ? null : numerator.doubleValue(),
                denominator == null ? null : denominator.doubleValue(), validMs, reasons);
        }
    }

    /** 한 번에 처리하는 보고서 수. */
    static final int BATCH = 10;
    /** 이만큼 실패한 보고서는 건너뛴다. 3초마다 같은 오류를 다시 남기며 뒤 보고서를 막지 않게 하려는 것이다. */
    static final int MAX_ATTEMPTS = 3;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final JsonMapper json;
    /**
     * 보고서별 실패 횟수. 메모리에만 두므로 워커를 다시 띄우면 포기한 보고서도 다시 3번 시도한다.
     * DB 에 실패 표시를 남기려면 마이그레이션(같이 쓰는 곳)이 필요해 두지 않았다. run 은 fixedDelay 로 겹치지 않는다.
     */
    private final Map<String, Integer> failures = new HashMap<>();

    public ReportComparisonJob(JdbcTemplate jdbc, TransactionTemplate tx, JsonMapper json) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
    }

    @Scheduled(fixedDelayString = "${worker.compare.interval-ms:3000}")
    public void run() {
        int givenUp = (int) failures.values().stream().filter(n -> n >= MAX_ATTEMPTS).count();
        // 포기한 보고서가 앞자리를 차지해도 새 보고서가 밀리지 않게 그만큼 더 읽고 걸러 낸다.
        List<String> reports = pending(BATCH + givenUp).stream()
            .filter(report -> failures.getOrDefault(report, 0) < MAX_ATTEMPTS).limit(BATCH).toList();
        for (String report : reports) {
            try {
                tx.executeWithoutResult(status -> process(report));
                failures.remove(report);
            } catch (RuntimeException e) {
                int attempt = failures.merge(report, 1, Integer::sum);
                log.error("보고서 지표 비교 실패 ({}/{}) report={}", attempt, MAX_ATTEMPTS, report, e);
                if (attempt >= MAX_ATTEMPTS) {
                    log.warn("보고서 지표 비교가 {}번 실패해 워커를 다시 띄울 때까지 건너뛴다 report={}", MAX_ATTEMPTS, report);
                }
            }
        }
    }

    List<String> pending() {
        return pending(BATCH);
    }

    /** 라운드의 최신 READY 판 중 지표 줄이 아직 없는 것. 모의 보고서는 실제 측정이 아니라 뺀다. */
    List<String> pending(int limit) {
        return jdbc.queryForList("""
            SELECT p.id FROM reports p JOIN rounds r ON r.id=p.round_id AND r.input_revision=p.input_revision
            WHERE p.status='READY' AND r.status='READY' AND p.model_version<>'mock-local'
              AND p.version=(SELECT MAX(v.version) FROM reports v WHERE v.round_id=p.round_id)
              AND NOT EXISTS (SELECT 1 FROM report_metrics m WHERE m.report_id=p.id)
            ORDER BY p.created_at, p.id LIMIT ?
            """, String.class, limit);
    }

    void process(String reportId) {
        var targets = jdbc.query("""
            SELECT p.id, r.id, r.user_id, r.question_snapshot, p.transcript_revision_id, p.observation_revision, r.ended_at
            FROM reports p JOIN rounds r ON r.id=p.round_id
            WHERE p.id=? AND NOT EXISTS (SELECT 1 FROM report_metrics m WHERE m.report_id=p.id)
            FOR UPDATE
            """, (rs, i) -> new Target(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
            rs.getString(5), (Integer) rs.getObject(6), rs.getTimestamp(7)), reportId);
        if (targets.isEmpty()) return;
        var target = targets.getFirst();
        Map<String, Definition> definitions = definitions();

        List<Row> rows = new ArrayList<>(speechRows(target.transcriptId()));
        if (target.observationRevision() != null) rows.addAll(nonverbalRows(target, definitions));
        for (Row row : rows) insertMetric(reportId, definitions.get(row.metricKey()), row);

        var previous = previousReport(target);
        if (previous == null) return;
        List<Row> before = storedRows(previous);
        // 비언어 규칙이 바뀐 두 답변은 비언어 지표를 비교하지 않는다. 이전 값은 기준선에 남기지 않는다
        // (화면은 이전 값이 있으면 차이를 보이므로). 말하기 지표는 그대로 비교한다
        boolean rulesChanged = target.observationRevision() != null && previous.observationRevision() != null
            && !ruleVersion(target.roundId(), target.observationRevision(), target.endedAt())
                .equals(ruleVersion(previous.roundId(), previous.observationRevision(), previous.endedAt()));
        if (rulesChanged) before = before.stream().filter(r -> !isNonverbal(r)).toList();
        Map<String, Row> beforeByKey = new HashMap<>();
        before.forEach(r -> beforeByKey.put(r.metricKey(), r));
        var comparisons = FeedbackComparator.compareReport(
            definitions.values().stream().map(Definition::rule).toList(),
            before.stream().map(Row::toMetric).toList(), rows.stream().map(Row::toMetric).toList());
        for (int i = 0; i < rows.size(); i++) {
            Row row = rows.get(i);
            var comparison = rulesChanged && isNonverbal(row)
                ? FeedbackComparator.rulesChanged(row.toMetric().toObservation()) : comparisons.get(i);
            insertComparison(target, previous, definitions.get(row.metricKey()), row, beforeByKey.get(row.metricKey()),
                comparison);
        }
        log.info("보고서 지표 {}개 저장, 직전 보고서와 비교 report={}", rows.size(), reportId);
    }

    Map<String, Definition> definitions() {
        Map<String, Definition> out = new HashMap<>();
        jdbc.query("""
            SELECT id, metric_key, definition_version, unit, direction, min_valid_duration_ms, thresholds, validation_status
            FROM metric_definitions WHERE definition_version IN (?, ?)
            """, rs -> {
            JsonNode thresholds = rs.getString(7) == null ? json.createObjectNode() : json.readTree(rs.getString(7));
            var rule = new MetricDefinition(rs.getString(2), rs.getString(3),
                MetricDefinition.Direction.valueOf(rs.getString(5)), (Integer) rs.getObject(6),
                number(thresholds, "min_abs_change"), number(thresholds, "min_relative_change"),
                "VALIDATED".equals(rs.getString(8)));
            out.put(rs.getString(2), new Definition(rs.getString(1), rs.getString(4), rule));
        }, VERSIONS.get(0), VERSIONS.get(1));
        return out;
    }

    private List<Row> speechRows(String transcriptId) {
        if (transcriptId == null) return List.of();
        List<SpanRow> spans = jdbc.query(
            "SELECT start_ms, end_ms, text FROM transcript_spans WHERE transcript_revision_id=? ORDER BY sequence",
            (rs, i) -> new SpanRow(rs.getInt(1), rs.getInt(2), rs.getString(3)), transcriptId);
        return SpeechReportMetrics.of(SpeechMetrics.of(spans)).stream().map(ReportComparisonJob::exact).toList();
    }

    private record SpanRow(int startMs, int endMs, String text) implements SpeechMetrics.Span {}

    /**
     * 비언어 지표는 vision 이 보낸 유효 관측 시간(observation_quality.valid_duration_ms)을 분모로 쓴다.
     * 품질 줄이 없는 지표는 관측하지 않은 것이라 줄을 만들지 않는다(관측 못 함 ≠ 0).
     */
    private List<Row> nonverbalRows(Target target, Map<String, Definition> definitions) {
        return jdbc.query("""
            SELECT d.metric_key, q.id, q.valid_duration_ms, q.quality_flags,
                   (SELECT COUNT(*) FROM behavior_events e WHERE e.round_id=q.round_id AND e.metric_id=d.id
                      AND e.observation_revision=q.observation_revision),
                   (SELECT COALESCE(SUM(e.end_ms-e.start_ms),0) FROM behavior_events e WHERE e.round_id=q.round_id
                      AND e.metric_id=d.id AND e.observation_revision=q.observation_revision)
            FROM observation_quality q JOIN metric_definitions d ON d.id=q.metric_id
            WHERE q.round_id=? AND q.observation_revision=? AND d.definition_version=?
            ORDER BY d.metric_key
            """, (rs, i) -> {
            String key = rs.getString(1);
            int validMs = rs.getInt(3);
            if (validMs <= 0) {
                List<String> flags = strings(rs.getString(4));
                return new Row(key, NonverbalReportMetrics.VERSION, "NOT_MEASURABLE", null, null, null, 0,
                    flags.isEmpty() ? List.of(NonverbalReportMetrics.NO_VALID_INTERVAL) : flags, rs.getString(2));
            }
            boolean ratio = "RATIO".equals(definitions.get(key).unit());
            BigDecimal numerator = BigDecimal.valueOf(ratio ? Math.min(rs.getLong(6), validMs) : rs.getLong(5));
            BigDecimal denominator = ratio ? BigDecimal.valueOf(validMs) : scale(validMs / 60000.0);
            return new Row(key, NonverbalReportMetrics.VERSION, "MEASURED", divide(numerator, denominator), numerator,
                denominator, validMs, List.of(), rs.getString(2));
        }, target.roundId(), target.observationRevision(), NonverbalReportMetrics.VERSION);
    }

    /** DB 가 value=분자/분모를 소수 6자리까지 확인하므로(tr_metric_insert) 반올림된 값 대신 다시 나눈다. */
    private static Row exact(ReportMetric metric) {
        if (metric.status() != ReportMetric.Status.MEASURED) {
            return new Row(metric.metricKey(), metric.definitionVersion(), metric.status().name(), null, null, null,
                metric.validDurationMs(), metric.reasonCodes(), null);
        }
        BigDecimal numerator = scale(metric.numerator());
        BigDecimal denominator = scale(metric.denominator());
        return new Row(metric.metricKey(), metric.definitionVersion(), "MEASURED", divide(numerator, denominator),
            numerator, denominator, metric.validDurationMs(), metric.reasonCodes(), null);
    }

    private void insertMetric(String reportId, Definition definition, Row row) {
        jdbc.update("""
            INSERT INTO report_metrics (report_id, metric_id, observation_quality_id, value, numerator, denominator,
                                        valid_duration_ms, measurement_status, reason_codes, details)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, reportId, definition.id(), row.qualityId(), row.value(), row.numerator(), row.denominator(), row.validMs(),
            row.status(), json.writeValueAsString(row.reasons()),
            json.writeValueAsString(Map.of("schema_version", "1", "definition_version", row.version(),
                "unit", definition.unit())));
    }

    private record Previous(String reportId, String roundId, int version, Integer observationRevision,
                            java.sql.Timestamp endedAt) {}

    private static boolean isNonverbal(Row row) {
        return NonverbalReportMetrics.VERSION.equals(row.version());
    }

    /**
     * 그 관측판을 만든 비언어 판정 규칙. vision 은 이벤트마다 RUBRIC_VERSION 을 보내고 api 가
     * behavior_events.model_version 에 남긴다. 이벤트가 하나도 없는 판은 그 답변이 끝나기 전에 마지막으로 저장된
     * 이벤트의 규칙으로 본다(운영은 vision 한 판만 돈다). 그것도 없으면 첫 규칙 nonverbal-v1 이다.
     * 배포 직후 다른 답변의 이벤트가 아직 없을 때 끝난, 이벤트 없는 답변은 이전 규칙으로 잘못 볼 수 있다.
     */
    String ruleVersion(String roundId, int observationRevision, java.sql.Timestamp endedAt) {
        String version = jdbc.queryForObject("""
            SELECT COALESCE(
              (SELECT MAX(e.model_version) FROM behavior_events e WHERE e.round_id=? AND e.observation_revision=?),
              (SELECT e.model_version FROM behavior_events e WHERE e.created_at <= ? ORDER BY e.created_at DESC LIMIT 1))
            """, String.class, roundId, observationRevision, endedAt);
        return version == null ? NonverbalReportMetrics.VERSION : version;
    }

    /** 같은 사용자가 같은 질문에 먼저 답한 라운드의 최신 READY 판(지표 줄이 있는 것). 재답변·다른 세션 모두 포함. */
    private Previous previousReport(Target target) {
        var found = jdbc.query("""
            SELECT p.id, r.id, p.version, p.observation_revision, r.ended_at FROM rounds r JOIN sessions s ON s.id=r.session_id
            JOIN reports p ON p.round_id=r.id AND p.input_revision=r.input_revision AND p.status='READY'
            WHERE r.user_id=? AND BINARY r.question_snapshot=BINARY ? AND r.id<>? AND r.status='READY'
              AND r.ended_at < ? AND s.deleted_at IS NULL AND s.status NOT IN ('DELETING','DELETED')
              AND p.model_version<>'mock-local'
              AND p.version=(SELECT MAX(v.version) FROM reports v WHERE v.round_id=r.id)
              AND EXISTS (SELECT 1 FROM report_metrics m WHERE m.report_id=p.id)
            ORDER BY r.ended_at DESC, r.id DESC LIMIT 1
            """, (rs, i) -> new Previous(rs.getString(1), rs.getString(2), rs.getInt(3), (Integer) rs.getObject(4),
                rs.getTimestamp(5)),
            target.userId(), target.question(), target.roundId(), target.endedAt());
        return found.isEmpty() ? null : found.getFirst();
    }

    private List<Row> storedRows(Previous previous) {
        return jdbc.query("""
            SELECT d.metric_key, d.definition_version, m.measurement_status, m.value, m.numerator, m.denominator,
                   m.valid_duration_ms, m.reason_codes, m.observation_quality_id
            FROM report_metrics m JOIN metric_definitions d ON d.id=m.metric_id WHERE m.report_id=?
            """, (rs, i) -> new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4),
            rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getInt(7), strings(rs.getString(8)), rs.getString(9)),
            previous.reportId());
    }

    private void insertComparison(Target target, Previous previous, Definition definition, Row current, Row before,
                                  FeedbackComparator.Comparison comparison) {
        String baselineId = UUID.randomUUID().toString();
        String status = before == null || before.value() == null ? "BASELINE_MISSING" : "ACTIVE";
        if ("ACTIVE".equals(status)) {
            // 지표마다 활성 기준선은 하나다(uq_goals_active_metric). 새 비교의 기준선이 최신이므로 앞선 것은 보관한다.
            jdbc.update("""
                UPDATE feedback_baselines SET status='ARCHIVED', updated_at=UTC_TIMESTAMP(6)
                WHERE user_id=? AND metric_id=? AND status='ACTIVE'
                """, target.userId(), definition.id());
        }
        jdbc.update("""
            INSERT INTO feedback_baselines (id, user_id, metric_id, baseline_round_id, baseline_report_id,
                                            baseline_value, baseline_context, status)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """, baselineId, target.userId(), definition.id(), previous.roundId(), previous.reportId(),
            before == null ? null : before.value(),
            json.writeValueAsString(Map.of("report_version", previous.version(),
                "valid_duration_ms", before == null ? 0 : before.validMs())),
            status);
        jdbc.update("""
            INSERT INTO feedback_comparisons (id, baseline_id, report_id, metric_id, value, valid_duration_ms,
                                              comparable, result, reason_codes)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """, UUID.randomUUID().toString(), baselineId, target.reportId(), definition.id(), current.value(),
            current.validMs(), comparison.comparable(), comparison.result().name(),
            json.writeValueAsString(comparison.reasons().stream().map(Enum::name).toList()));
    }

    private List<String> strings(String array) {
        List<String> out = new ArrayList<>();
        if (array != null) json.readTree(array).forEach(node -> out.add(node.asString()));
        return out;
    }

    private static Double number(JsonNode node, String field) {
        return node.path(field).isNumber() ? node.path(field).asDouble() : null;
    }

    private static BigDecimal scale(double value) {
        return BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP);
    }

    private static BigDecimal divide(BigDecimal numerator, BigDecimal denominator) {
        return numerator.divide(denominator, 6, RoundingMode.HALF_UP);
    }
}
