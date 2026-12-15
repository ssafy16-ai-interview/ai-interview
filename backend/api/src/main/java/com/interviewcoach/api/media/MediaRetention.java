package com.interviewcoach.api.media;

import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class MediaRetention {
    private static final Logger log = LoggerFactory.getLogger(MediaRetention.class);
    private static final String OWNED_MEDIA = """
        FROM media_assets a JOIN rounds r ON r.id=a.round_id JOIN sessions s ON s.id=r.session_id
        WHERE s.deleted_at IS NULL AND s.status NOT IN ('DELETING','DELETED')
          AND s.expires_at>UTC_TIMESTAMP(6) AND (r.capture_config->>'$.object_storage' <=> 'mock-local')=?
        """;
    private static final String MEDIA_EXPIRED = """
        AND a.deleted_at IS NULL AND (
          (a.status IN ('READY','EXPIRED') AND a.expires_at<=UTC_TIMESTAMP(6) AND a.object_key IS NOT NULL)
          OR (a.kind='ORIGINAL_VIDEO' AND a.status IN ('UPLOADING','FINALIZING','FAILED')
              AND a.created_at+INTERVAL 24 HOUR<=UTC_TIMESTAMP(6)))
        """;
    private static final String OWNED_CHUNKS = OWNED_MEDIA.replace(
        "FROM media_assets a", "FROM upload_chunks c JOIN media_assets a ON a.id=c.media_id")
        + " AND c.expires_at<=UTC_TIMESTAMP(6) AND a.created_at+INTERVAL 24 HOUR<=UTC_TIMESTAMP(6)";

    private final JdbcTemplate db;
    private final TransactionTemplate transaction;
    private final VideoStorage files;
    private final boolean localStorage;

    MediaRetention(JdbcTemplate db, TransactionTemplate transaction, VideoStorage files) {
        this.db = db;
        this.transaction = transaction;
        this.files = files;
        this.localStorage = files instanceof LocalVideoStorage;
    }

    private record Asset(String id, String user) {}
    private record Chunk(String id, int sequence, String user) {}

    @Scheduled(fixedDelay = 300_000, scheduler = "mediaMaintenanceScheduler")
    void expireMedia() {
        var assets = db.query("SELECT a.id,s.user_id " + OWNED_MEDIA + MEDIA_EXPIRED
                + " ORDER BY a.expires_at,a.id LIMIT 50",
            (row, index) -> new Asset(row.getString(1), row.getString(2)), localStorage);
        for (var asset : assets) {
            purge("media", asset.user(), () -> {
                var keys = db.queryForList("""
                    SELECT COALESCE(a.object_key, CONCAT('originals/',a.id,IF(a.mime_type='video/mp4','.mp4','.webm')))
                    """ + OWNED_MEDIA + MEDIA_EXPIRED + " AND a.id=? AND s.user_id=? FOR UPDATE",
                    String.class, localStorage, asset.id(), asset.user());
                if (keys.isEmpty()) return;
                remove(keys.getFirst());
                db.update("""
                    UPDATE media_assets SET status='EXPIRED',object_key=NULL WHERE id=?
                    """, asset.id());
            });
        }

        var chunks = db.query("SELECT a.id,c.sequence,s.user_id " + OWNED_CHUNKS
                + " ORDER BY c.expires_at,a.id,c.sequence LIMIT 100",
            (row, index) -> new Chunk(row.getString(1), row.getInt(2), row.getString(3)), localStorage);
        for (var chunk : chunks) {
            purge("upload chunk", chunk.user(), () -> {
                var keys = db.queryForList("SELECT c.object_key " + OWNED_CHUNKS
                        + " AND a.id=? AND c.sequence=? AND s.user_id=? FOR UPDATE",
                    String.class, localStorage, chunk.id(), chunk.sequence(), chunk.user());
                if (keys.isEmpty()) return;
                remove(keys.getFirst());
                db.update("DELETE FROM upload_chunks WHERE media_id=? AND sequence=?", chunk.id(), chunk.sequence());
            });
        }
    }

    private void purge(String category, String user, Runnable action) {
        try {
            transaction.executeWithoutResult(status -> {
                if (!db.queryForList("SELECT id FROM users WHERE id=? AND status='ACTIVE' FOR UPDATE", String.class, user)
                    .isEmpty()) action.run();
            });
        } catch (RuntimeException failure) {
            log.warn("Could not purge expired {} ({}); will retry on next sweep", category, SessionPurge.reason(failure));
        }
    }

    private void remove(String key) {
        try {
            files.remove(key);
        } catch (IOException failure) {
            throw new IllegalStateException("Could not remove an expired object", failure);
        }
    }
}
