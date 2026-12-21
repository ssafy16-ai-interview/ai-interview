package com.interviewcoach.worker.compare;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/** DB 없이 계속 실패하는 보고서를 3번 뒤 건너뛰고, 뒤 보고서가 막히지 않는지 확인한다. */
class ReportComparisonJobRetryTest {

    @Test
    void alwaysFailingReportIsTriedThreeTimesOnly() {
        var job = new FakeJob(List.of("bad"), Set.of("bad"));

        for (int i = 0; i < 10; i++) job.run();

        assertThat(job.attempts("bad")).isEqualTo(ReportComparisonJob.MAX_ATTEMPTS);
    }

    @Test
    void newReportIsProcessedBehindTenGivenUpReports() {
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < ReportComparisonJob.BATCH; i++) bad.add("bad-" + i);
        var job = new FakeJob(bad, Set.copyOf(bad));
        for (int i = 0; i < ReportComparisonJob.MAX_ATTEMPTS; i++) job.run();

        List<String> withNew = new ArrayList<>(bad);
        withNew.add("good");
        job.reports = withNew;
        job.run();

        assertThat(job.attempts("good")).isEqualTo(1);
        assertThat(job.limits.getLast()).isEqualTo(ReportComparisonJob.BATCH * 2);
        bad.forEach(id -> assertThat(job.attempts(id)).isEqualTo(ReportComparisonJob.MAX_ATTEMPTS));
    }

    @Test
    void successClearsFailureCount() {
        var job = new FakeJob(List.of("flaky"), Set.of());
        // 실패, 성공, 실패, 실패 뒤에도 연속 실패는 2번이라 다섯 번째에도 다시 시도한다.
        job.script.addAll(List.of(true, false, true, true, true));

        for (int i = 0; i < 5; i++) job.run();

        assertThat(job.attempts("flaky")).isEqualTo(5);
    }

    /** pending·process 만 바꾼 작업. 트랜잭션은 아무것도 하지 않는 관리자로 돈다. */
    private static final class FakeJob extends ReportComparisonJob {
        List<String> reports;
        final Set<String> alwaysFail;
        final Deque<Boolean> script = new ArrayDeque<>();
        final Map<String, Integer> calls = new HashMap<>();
        final List<Integer> limits = new ArrayList<>();

        FakeJob(List<String> reports, Set<String> alwaysFail) {
            super(null, new TransactionTemplate(new NoopTransactionManager()), JsonMapper.builder().build());
            this.reports = reports;
            this.alwaysFail = alwaysFail;
        }

        @Override
        List<String> pending(int limit) {
            limits.add(limit);
            return reports.stream().limit(limit).toList();
        }

        @Override
        void process(String reportId) {
            calls.merge(reportId, 1, Integer::sum);
            boolean fail = alwaysFail.contains(reportId) || (!script.isEmpty() && script.poll());
            if (fail) throw new IllegalStateException("합성 실패 " + reportId);
        }

        int attempts(String reportId) {
            return calls.getOrDefault(reportId, 0);
        }
    }

    private static final class NoopTransactionManager implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {}

        @Override
        public void rollback(TransactionStatus status) {}
    }
}
