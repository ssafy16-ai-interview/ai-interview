package com.interviewcoach.worker.compare;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * MySQL(api Flyway 로 V10 까지 적용된 DB)에서 지표 저장·직전 보고서 비교를 확인한다.
 * MYSQL_URL·MYSQL_USER·MYSQL_PASSWORD 가 없으면 건너뛴다.
 */
class ReportComparisonJobTest {
    private static final String QUESTION = "최근 프로젝트에서 어려웠던 문제를 말해 주세요.";
    private final String user = id();
    private final String session = id();
    private final String laterSession = id();
    private final String thirdSession = id();
    private final String firstRound = id();
    private final String secondRound = id();
    private final String thirdRound = id();
    private JdbcTemplate sql;
    private ReportComparisonJob job;

    @BeforeEach
    void connect() {
        String url = System.getenv("MYSQL_URL");
        assumeTrue(url != null && System.getenv("MYSQL_USER") != null, "MySQL 환경이 없다");
        var source = new DriverManagerDataSource(url, System.getenv("MYSQL_USER"), System.getenv("MYSQL_PASSWORD"));
        var schema = new JdbcTemplate(source);
        boolean migrated = schema.queryForObject("""
            SELECT COUNT(*) FROM information_schema.tables
            WHERE table_schema = DATABASE() AND table_name = 'metric_definitions'
            """, Integer.class) == 1
            && schema.queryForObject("SELECT COUNT(*) FROM metric_definitions WHERE definition_version = 'speech-v1'",
            Integer.class) == 3;
        assumeTrue(migrated, "api Flyway V10 이 적용되지 않은 DB 다");
        sql = schema;
        job =new ReportComparisonJob(sql, new TransactionTemplate(new DataSourceTransactionManager(source)),
            JsonMapper.builder().build());
        sql.update("INSERT INTO users (id, provider, provider_subject) VALUES (?, 'GOOGLE', ?)", user, user);
        for (String id : List.of(session, laterSession, thirdSession)) {
            sql.update("INSERT INTO sessions (id, user_id, settings_snapshot, policy_version) VALUES (?, ?, JSON_OBJECT(), 'test')",
                id, user);
        }
    }

    @AfterEach
    void clean() {
        if (sql == null) return;
        sql.update("DELETE c FROM feedback_comparisons c JOIN feedback_baselines b ON b.id=c.baseline_id WHERE b.user_id=?",
            user);
        sql.update("DELETE FROM feedback_baselines WHERE user_id=?", user);
        for (String round : List.of(firstRound, secondRound, thirdRound)) {
            sql.update("DELETE m FROM report_metrics m JOIN reports p ON p.id=m.report_id WHERE p.round_id=?", round);
            sql.update("DELETE FROM reports WHERE round_id=?", round);
            sql.update("DELETE FROM behavior_events WHERE round_id=?", round);
            sql.update("DELETE FROM observation_quality WHERE round_id=?", round);
            sql.update("DELETE s FROM transcript_spans s JOIN transcript_revisions t ON t.id=s.transcript_revision_id "
                + "WHERE t.round_id=?", round);
            sql.update("DELETE FROM transcript_revisions WHERE round_id=?", round);
            sql.update("DELETE FROM rounds WHERE id=?", round);
        }
        sql.update("DELETE FROM sessions WHERE id IN (?, ?, ?)", session, laterSession, thirdSession);
        sql.update("DELETE FROM users WHERE id=?", user);
    }

    @Test
    void storesMetricsAndComparesWithThePreviousAnswerToTheSameQuestion() {
        String firstReport = readyRound(firstRound, session, 1, 3, "음 저는 배포 오류를 맡았습니다. 어 로그를 정리했습니다.");
        String secondReport = readyRound(secondRound, laterSession, 2, 1, "저는 배포 직전 로그인 오류를 맡아 로그로 원인을 찾았습니다.");

        assertThat(job.pending()).contains(firstReport);
        job.run();

        // 첫 답변은 비교할 이전 답변이 없어 지표만 남는다
        assertThat(metricCount(firstReport)).isEqualTo(5);  // 말하기 3 + 손·미소 2
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM feedback_comparisons WHERE report_id=?", Integer.class,
            firstReport)).isZero();
        Map<String, Object> hand = sql.queryForMap("""
            SELECT m.value, m.numerator, m.denominator, m.observation_quality_id IS NOT NULL AS linked
            FROM report_metrics m JOIN metric_definitions d ON d.id=m.metric_id
            WHERE m.report_id=? AND d.metric_key='HAND_NEAR_FACE'
            """, firstReport);
        assertThat(((Number) hand.get("value")).doubleValue()).isEqualTo(3.0);  // 1분 동안 3번
        assertThat(((Number) hand.get("linked")).intValue()).isEqualTo(1);

        // 두 번째 답변은 첫 답변과 비교한다. 판정 기준이 검증 전이라 방향은 정하지 않는다
        assertThat(metricCount(secondReport)).isEqualTo(5);
        var results = sql.queryForList("""
            SELECT d.metric_key, c.result, c.comparable, b.baseline_value FROM feedback_comparisons c
            JOIN feedback_baselines b ON b.id=c.baseline_id JOIN metric_definitions d ON d.id=c.metric_id
            WHERE c.report_id=? ORDER BY d.metric_key
            """, secondReport);
        assertThat(results).hasSize(5);
        assertThat(results).filteredOn(r -> "HAND_NEAR_FACE".equals(r.get("metric_key"))).singleElement()
            .satisfies(r -> {
                assertThat(r.get("result")).isEqualTo("PENDING_CRITERIA");
                assertThat(((Number) r.get("baseline_value")).doubleValue()).isEqualTo(3.0);
            });
        assertThat(results).filteredOn(r -> "SPEECH_RATE".equals(r.get("metric_key"))).singleElement()
            .satisfies(r -> assertThat(r.get("result")).isEqualTo("NOT_COMPARABLE"));  // 말 속도는 방향이 없다
        assertThat(job.pending()).doesNotContain(firstReport, secondReport);
    }

    /** 운영 12-15: 세 번째 답변에서 활성 기준선 고유키(uq_goals_active_metric)가 겹쳐 3초마다 실패를 반복했다. */
    @Test
    void thirdAnswerArchivesThePreviousBaselineInsteadOfFailing() {
        readyRound(firstRound, session, 1, 3, "음 저는 배포 오류를 맡았습니다. 어 로그를 정리했습니다.");
        readyRound(secondRound, laterSession, 2, 1, "저는 배포 직전 로그인 오류를 맡아 로그로 원인을 찾았습니다.");
        job.run();
        String thirdReport = readyRound(thirdRound, thirdSession, 3, 2, "로그를 모아 원인을 좁히고 배포를 다시 했습니다.");

        job.run();

        assertThat(metricCount(thirdReport)).isEqualTo(5);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM feedback_comparisons WHERE report_id=?", Integer.class,
            thirdReport)).isEqualTo(5);
        // 지표마다 활성 기준선은 최신 하나(두 번째 답변)이고, 앞선 기준선은 보관된다
        var active = sql.queryForList("""
            SELECT b.baseline_round_id FROM feedback_baselines b WHERE b.user_id=? AND b.status='ACTIVE'
            """, String.class, user);
        assertThat(active).hasSize(5).containsOnly(secondRound);
        assertThat(sql.queryForObject("SELECT COUNT(*) FROM feedback_baselines WHERE user_id=? AND status='ARCHIVED'",
            Integer.class, user)).isEqualTo(5);
        assertThat(job.pending()).doesNotContain(thirdReport);
    }

    /** nonverbal-v2(12-22): 최소 지속 시간을 줄인 규칙의 답변과 이전 규칙의 답변은 비언어 수치를 비교하지 않는다. */
    @Test
    void doesNotCompareNonverbalMetricsAcrossRuleVersions() {
        readyRound(firstRound, session, 1, 3, "음 저는 배포 오류를 맡았습니다. 어 로그를 정리했습니다.", "nonverbal-v1");
        job.run();
        String secondReport = readyRound(secondRound, laterSession, 2, 1, "저는 배포 직전 로그인 오류를 맡아 로그로 원인을 찾았습니다.",
            "nonverbal-v2");

        job.run();

        var results = sql.queryForList("""
            SELECT d.metric_key, c.result, c.comparable, c.reason_codes, b.baseline_value, b.status FROM feedback_comparisons c
            JOIN feedback_baselines b ON b.id=c.baseline_id JOIN metric_definitions d ON d.id=c.metric_id
            WHERE c.report_id=? ORDER BY d.metric_key
            """, secondReport);
        assertThat(results).hasSize(5);
        // 손·미소(미소는 이벤트가 없어도 답변 규칙을 따른다): 이전 값을 남기지 않고 비교 불가
        assertThat(results).filteredOn(r -> List.of("HAND_NEAR_FACE", "SMILE").contains(r.get("metric_key"))).hasSize(2)
            .allSatisfy(r -> {
                assertThat(r.get("result")).isEqualTo("NOT_COMPARABLE");
                assertThat(r.get("baseline_value")).isNull();
                assertThat(r.get("reason_codes").toString()).contains("DEFINITION_CHANGED");
            });
        // 말하기 지표는 그대로 비교한다
        assertThat(results).filteredOn(r -> "FILLER_RATE".equals(r.get("metric_key"))).singleElement()
            .satisfies(r -> assertThat(r.get("baseline_value")).isNotNull());
        // 현재 지표 값은 그대로 저장한다
        assertThat(metricCount(secondReport)).isEqualTo(5);
    }

    private String readyRound(String round, String inSession, int sequence, int handEvents, String text) {
        return readyRound(round, inSession, sequence, handEvents, text, "nonverbal-v1");
    }

    private String readyRound(String round, String inSession, int sequence, int handEvents, String text, String rules) {
        sql.update("""
            INSERT INTO rounds (id, session_id, user_id, sequence_no, kind, status, question_snapshot, question_category,
                                rubric_snapshot, capture_config, stage_status, started_at, ended_at)
            VALUES (?, ?, ?, 1, 'ROOT', 'READY', ?, 'EXPERIENCE', JSON_OBJECT(), JSON_OBJECT(), JSON_OBJECT(),
                    UTC_TIMESTAMP(6) - INTERVAL ? MINUTE, UTC_TIMESTAMP(6) - INTERVAL ? MINUTE)
            """, round, inSession, user, QUESTION, 10 - sequence * 2, 9 - sequence * 2);
        String transcript = id();
        sql.update("INSERT INTO transcript_revisions (id, round_id, status, source) VALUES (?, ?, 'OPEN', 'STT')",
            transcript, round);
        sql.update("INSERT INTO transcript_spans (id, transcript_revision_id, sequence, start_ms, end_ms, text) "
            + "VALUES (?, ?, 0, 0, 20000, ?)", id(), transcript, text);
        sql.update("UPDATE transcript_revisions SET status='FINAL', finalized_at=UTC_TIMESTAMP(6) WHERE id=?", transcript);
        for (String metric : List.of("HAND_NEAR_FACE", "SMILE")) {
            sql.update("""
                INSERT INTO observation_quality (id, round_id, metric_id, observation_revision, valid_duration_ms,
                                                 valid_intervals, effective_fps, coverage_ratio, quality_flags)
                SELECT ?, ?, id, 1, 60000, '[[0,60000]]', 5, 1, '[]' FROM metric_definitions
                WHERE metric_key=? AND definition_version='nonverbal-v1'
                """, id(), round, metric);
        }
        for (int i = 0; i < handEvents; i++) {
            sql.update("""
                INSERT INTO behavior_events (id, round_id, metric_id, event_key, observation_revision, start_ms, end_ms,
                                             verification, measurements, model_version)
                SELECT ?, ?, id, ?, 1, ?, ?, 'CANDIDATE', '{}', ? FROM metric_definitions
                WHERE metric_key='HAND_NEAR_FACE' AND definition_version='nonverbal-v1'
                """, id(), round, "k" + i, i * 10000, i * 10000 + 800, rules);
        }
        String report = id();
        sql.update("""
            INSERT INTO reports (id, round_id, transcript_revision_id, version, input_revision, status, summary,
                                 input_snapshot, model_version, prompt_version, rubric_version, observation_revision)
            VALUES (?, ?, ?, 1, 1, 'READY', '요약', JSON_OBJECT(), 'test-model', 'p1', 'v1', 1)
            """, report, round, transcript);
        return report;
    }

    private int metricCount(String report) {
        return sql.queryForObject("SELECT COUNT(*) FROM report_metrics WHERE report_id=?", Integer.class, report);
    }

    private static String id() {
        return UUID.randomUUID().toString();
    }
}
