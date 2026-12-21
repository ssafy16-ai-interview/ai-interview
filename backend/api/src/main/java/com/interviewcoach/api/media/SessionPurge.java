package com.interviewcoach.api.media;

import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class SessionPurge {
    private static final Logger log = LoggerFactory.getLogger(SessionPurge.class);
    private static final List<String> REMOVE_SESSION_DATA = List.of(
        "DELETE FROM session_baselines WHERE session_id=?",
        """
        DELETE FROM chat_citations WHERE report_id IN (
            SELECT p.id FROM reports p JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?)
        """,
        """
        DELETE c FROM chat_citations c JOIN feedback_items f ON f.id=c.feedback_item_id
          JOIN reports p ON p.id=f.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?
        """,
        """
        DELETE c FROM chat_citations c JOIN chat_messages m ON m.id=c.message_id
          JOIN chat_conversations v ON v.id=m.conversation_id JOIN reports p ON p.id=v.context_report_id
          JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?
        """,
        "DELETE f FROM feedback_comparisons f JOIN reports p ON p.id=f.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?",
        "DELETE s FROM session_baselines s JOIN feedback_baselines b ON b.id=s.baseline_id JOIN rounds r ON r.id=b.baseline_round_id WHERE r.session_id=?",
        "DELETE f FROM feedback_comparisons f JOIN feedback_baselines b ON b.id=f.baseline_id JOIN rounds r ON r.id=b.baseline_round_id WHERE r.session_id=?",
        "DELETE b FROM feedback_baselines b JOIN rounds r ON r.id=b.baseline_round_id WHERE r.session_id=?",
        "DELETE m FROM report_metrics m JOIN reports p ON p.id=m.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?",
        "DELETE e FROM evidence e JOIN feedback_items f ON f.id=e.feedback_item_id JOIN reports p ON p.id=f.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?",
        "DELETE f FROM feedback_items f JOIN reports p ON p.id=f.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?",
        "DELETE s FROM followup_sources s JOIN followup_candidates c ON c.id=s.candidate_id JOIN reports p ON p.id=c.report_id JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?",
        "DELETE o FROM outbox_events o JOIN analysis_jobs j ON j.id=o.job_id JOIN rounds r ON r.id=j.round_id WHERE r.session_id=?",
        "DELETE e FROM processed_events e JOIN rounds r ON r.id=e.round_id WHERE r.session_id=?",
        "DELETE j FROM analysis_jobs j JOIN rounds r ON r.id=j.round_id WHERE r.session_id=?",
        "DELETE t FROM realtime_tickets t JOIN rounds r ON r.id=t.round_id WHERE r.session_id=?",
        "DELETE o FROM observation_batches o JOIN rounds r ON r.id=o.round_id WHERE r.session_id=?",
        "DELETE o FROM observation_quality o JOIN rounds r ON r.id=o.round_id WHERE r.session_id=?",
        "DELETE b FROM behavior_events b JOIN rounds r ON r.id=b.round_id WHERE r.session_id=?",
        "DELETE c FROM upload_chunks c JOIN media_assets a ON a.id=c.media_id JOIN rounds r ON r.id=a.round_id WHERE r.session_id=?",
        "DELETE FROM idempotency_keys WHERE response_body->>'$.session.id'=?"
    );
    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final VideoStorage files;
    private final boolean localStorage;

    SessionPurge(JdbcTemplate db, TransactionTemplate transaction, VideoStorage files) {
        this.db = db;
        this.transaction = transaction;
        this.files = files;
        this.localStorage = files instanceof LocalVideoStorage;
    }

    record Target(String id, String session, int attempt) {}
    record AccountTarget(String id, String user, int attempt) {}

    @Scheduled(fixedDelay = 1500, scheduler = "mediaMaintenanceScheduler")
    void process() {
        var candidates = db.query("""
            SELECT j.id,j.session_id,j.attempt FROM deletion_jobs j
            WHERE j.target_type='SESSION' AND j.status='QUEUED' AND j.next_attempt_at <= UTC_TIMESTAMP(6)
              AND NOT EXISTS (SELECT 1 FROM rounds r JOIN media_assets m ON m.round_id=r.id
                WHERE r.session_id=j.session_id AND (r.capture_config->>'$.object_storage' <=> 'mock-local') <> ?)
            ORDER BY j.requested_at,j.id LIMIT 1
            """, (row, n) -> new Target(row.getString(1), row.getString(2), row.getInt(3)), localStorage);
        if (candidates.isEmpty()) return;
        Target target = candidates.getFirst();
        try {
            transaction.executeWithoutResult(status -> {
                int claimed = db.update("""
                    UPDATE deletion_jobs SET status='RUNNING' WHERE id=? AND status='QUEUED'
                    """, target.id());
                if (claimed != 1) return;
                removeFiles(target.session());
                purge(target);
            });
        } catch (RuntimeException unable) {
            log.warn("Session purge failed (attempt {}: {})", target.attempt() + 1, reason(unable));
            db.update("""
                UPDATE deletion_jobs SET status=?, attempt=attempt+1,
                    next_attempt_at=UTC_TIMESTAMP(6)+INTERVAL 10 SECOND
                WHERE id=? AND status='QUEUED' AND attempt=?
                """, target.attempt() >= 2 ? "FAILED" : "QUEUED", target.id(), target.attempt());
        }
    }

    @Scheduled(fixedDelay = 2000, scheduler = "mediaMaintenanceScheduler")
    void purgeAccount() {
        var candidates = db.query("""
            SELECT j.id,j.user_id,j.attempt FROM deletion_jobs j JOIN users u ON u.id=j.user_id
            WHERE j.target_type='USER' AND j.status='QUEUED' AND j.next_attempt_at<=UTC_TIMESTAMP(6)
              AND u.status='DELETING' AND NOT EXISTS (SELECT 1 FROM sessions s WHERE s.user_id=u.id)
            ORDER BY j.requested_at,j.id LIMIT 1
            """, (row, n) -> new AccountTarget(row.getString(1),row.getString(2),row.getInt(3)));
        if (candidates.isEmpty()) return;
        var target = candidates.getFirst();
        try {
            transaction.executeWithoutResult(status -> {
                if (db.update("UPDATE deletion_jobs SET status='RUNNING' WHERE id=? AND status='QUEUED'", target.id()) != 1) return;
                String user = target.user();
                db.update("""
                    DELETE c FROM chat_citations c JOIN chat_messages m ON m.id=c.message_id
                      JOIN chat_conversations v ON v.id=m.conversation_id WHERE v.user_id=?
                    """, user);
                db.queryForList("""
                    SELECT m.id FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id
                    WHERE c.user_id=? ORDER BY m.conversation_id,m.sequence_no DESC
                    """, String.class,user).forEach(id -> db.update("DELETE FROM chat_messages WHERE id=?", id));
                db.update("DELETE FROM chat_conversations WHERE user_id=?", user);
                db.update("""
                    UPDATE auth_refresh_tokens t JOIN auth_token_families f ON f.id=t.family_id
                    SET t.consumed_at=NULL,t.replaced_by_id=NULL WHERE f.user_id=?
                    """, user);
                db.update("DELETE t FROM auth_refresh_tokens t JOIN auth_token_families f ON f.id=t.family_id WHERE f.user_id=?", user);
                db.update("DELETE FROM auth_token_families WHERE user_id=?", user);
                db.update("DELETE FROM auth_email_credentials WHERE user_id=?", user);
                db.update("DELETE FROM consent_records WHERE user_id=?", user);
                db.update("DELETE FROM idempotency_keys WHERE user_id=?", user);
                db.update("UPDATE deletion_jobs SET user_id=NULL WHERE user_id=?", user);
                db.update("DELETE FROM users WHERE id=? AND status='DELETING'", user);
                db.update("""
                    UPDATE deletion_jobs SET status='SUCCEEDED',attempt=attempt+1,
                      progress=JSON_OBJECT('access','SUCCEEDED','sessions','SUCCEEDED','account','SUCCEEDED'),
                      finished_at=UTC_TIMESTAMP(6),expires_at=UTC_TIMESTAMP(6)+INTERVAL 7 DAY WHERE id=?
                    """, target.id());
            });
        } catch (RuntimeException unable) {
            log.warn("Account purge failed (attempt {}: {})", target.attempt() + 1, reason(unable));
            db.update("""
                UPDATE deletion_jobs SET status=?,attempt=attempt+1,next_attempt_at=UTC_TIMESTAMP(6)+INTERVAL 10 SECOND
                WHERE id=? AND status='QUEUED' AND attempt=?
                """, target.attempt() >= 2 ? "FAILED" : "QUEUED", target.id(), target.attempt());
        }
    }

    // 정리 실패의 가장 안쪽 원인. 사용자용 문구가 아니라 저장소 응답 코드 같은 운영 단서를 로그에 남긴다.
    static String reason(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        return root.getMessage() == null ? root.getClass().getSimpleName() : root.getMessage();
    }

    private void removeFiles(String session) {
        var paths = db.queryForList("""
            SELECT m.object_key FROM media_assets m JOIN rounds r ON r.id=m.round_id
                WHERE r.session_id=? AND m.object_key IS NOT NULL
            UNION SELECT c.object_key FROM upload_chunks c JOIN media_assets m ON m.id=c.media_id
                JOIN rounds r ON r.id=m.round_id WHERE r.session_id=?
            """, String.class, session, session);
        try {
            for (String path : paths) files.remove(path);
        } catch (IOException unable) {
            throw new IllegalStateException("Cannot remove interview files", unable);
        }
    }

    private void purge(Target target) {
        REMOVE_SESSION_DATA.forEach(statement -> db.update(statement, target.session()));
        while (db.update("""
            DELETE a FROM media_assets a JOIN rounds r ON r.id=a.round_id
              LEFT JOIN media_assets child ON child.source_media_id=a.id AND child.round_id=a.round_id
            WHERE r.session_id=? AND child.id IS NULL
            """, target.session()) > 0) {
            // Delete derived assets before their source rows without dropping evidence storage constraints.
        }
        db.queryForList("""
            SELECT m.id FROM chat_messages m JOIN chat_conversations c ON c.id=m.conversation_id
              JOIN reports p ON p.id=c.context_report_id JOIN rounds r ON r.id=p.round_id
            WHERE r.session_id=? ORDER BY m.conversation_id,m.sequence_no DESC
            """, String.class, target.session()).forEach(id -> db.update("DELETE FROM chat_messages WHERE id=?", id));
        db.update("""
            DELETE c FROM chat_conversations c JOIN reports p ON p.id=c.context_report_id
              JOIN rounds r ON r.id=p.round_id WHERE r.session_id=?
            """, target.session());
        var rounds = db.queryForList("SELECT id FROM rounds WHERE session_id=? ORDER BY sequence_no DESC", String.class, target.session());
        for (String round : rounds) {
            db.update("DELETE FROM followup_candidates WHERE report_id IN (SELECT id FROM reports WHERE round_id=?)", round);
            db.update("DELETE FROM reports WHERE round_id=?", round);
            db.update("DELETE s FROM transcript_spans s JOIN transcript_revisions t ON t.id=s.transcript_revision_id WHERE t.round_id=?", round);
            db.queryForList("SELECT id FROM transcript_revisions WHERE round_id=? ORDER BY revision_no DESC", String.class, round)
                .forEach(revision -> db.update("DELETE FROM transcript_revisions WHERE id=?", revision));
            db.update("DELETE FROM rounds WHERE id=?", round);
        }
        db.update("UPDATE deletion_jobs SET session_id=NULL WHERE id=?", target.id());
        db.update("DELETE FROM sessions WHERE id=? AND status='DELETING'", target.session());
        db.update("""
            UPDATE deletion_jobs SET status='SUCCEEDED',attempt=attempt+1,
                progress=JSON_OBJECT('access','SUCCEEDED','media','SUCCEEDED','database','SUCCEEDED'),
                finished_at=UTC_TIMESTAMP(6),expires_at=UTC_TIMESTAMP(6)+INTERVAL 7 DAY WHERE id=?
            """, target.id());
    }
}
