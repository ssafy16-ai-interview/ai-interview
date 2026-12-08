package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.TranscriptSpan;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Optional;

/**
 * api 가 만든 analysis_jobs·transcript_* 테이블을 worker 쪽에서 쓰는 부분.
 * <p>
 * claim 규칙은 api 의 Mock worker({@code MockInterviewMapper.claim})와 같다: QUEUED 이고 기한 안인 작업만
 * RUNNING 으로 바꾸며 attempt·lease_token 을 1 올린다. 결과에는 DB 의 attempt·lease_token 을 실어야
 * api 가 낡은 실행의 결과를 거른다.
 */
public class AnalysisJobStore {

    public record Lease(int attempt, long leaseToken) {
    }

    private final JdbcTemplate jdbc;
    private final String owner;

    public AnalysisJobStore(JdbcTemplate jdbc, String owner) {
        this.jdbc = jdbc;
        this.owner = owner;
    }

    /** 이 worker 가 실행권을 얻으면 그 lease, 이미 다른 곳이 가져갔거나 기한이 지났으면 empty. */
    public Optional<Lease> claim(String jobId, String roundId, int inputRevision) {
        int updated = jdbc.update("""
            UPDATE analysis_jobs SET status='RUNNING', attempt=attempt+1, lease_token=lease_token+1,
                lease_owner=?, lease_expires_at=deadline_at, heartbeat_at=UTC_TIMESTAMP(6),
                started_at=UTC_TIMESTAMP(6)
            WHERE id=? AND round_id=? AND input_revision=? AND stage='LLM_EVALUATE'
              AND status='QUEUED' AND deadline_at > UTC_TIMESTAMP(6)
            """, owner, jobId, roundId, inputRevision);
        if (updated != 1) {
            return Optional.empty();
        }
        return jdbc.query("""
                SELECT attempt, lease_token FROM analysis_jobs
                WHERE id=? AND status='RUNNING' AND lease_owner=?
                """, (rs, i) -> new Lease(rs.getInt(1), rs.getLong(2)), jobId, owner)
            .stream().findFirst();
    }

    /** 이 라운드의 FINAL 전사 판 발화. 판이 없거나 FINAL 이 아니거나 다른 라운드 것이면 empty. */
    public Optional<List<TranscriptSpan>> finalSpans(String revisionId, String roundId) {
        Integer found = jdbc.queryForObject("""
            SELECT COUNT(*) FROM transcript_revisions WHERE id=? AND round_id=? AND status='FINAL'
            """, Integer.class, revisionId, roundId);
        if (found == null || found == 0) {
            return Optional.empty();
        }
        List<TranscriptSpan> spans = jdbc.query("""
                SELECT id, start_ms, end_ms, text FROM transcript_spans
                WHERE transcript_revision_id=? ORDER BY sequence
                """, (rs, i) -> new TranscriptSpan(rs.getString(1), rs.getInt(2), rs.getInt(3), rs.getString(4)),
            revisionId);
        return spans.isEmpty() ? Optional.empty() : Optional.of(spans);
    }
}
