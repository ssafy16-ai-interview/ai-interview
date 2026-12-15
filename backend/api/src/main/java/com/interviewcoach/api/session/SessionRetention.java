package com.interviewcoach.api.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
class SessionRetention {
    private static final Logger log = LoggerFactory.getLogger(SessionRetention.class);
    private final SessionDeletionMapper store;
    private final SessionDeletion deletion;
    private final TransactionTemplate transaction;

    SessionRetention(SessionDeletionMapper store, SessionDeletion deletion, TransactionTemplate transaction) {
        this.store = store;
        this.deletion = deletion;
        this.transaction = transaction;
    }

    @Scheduled(fixedDelay = 300_000, scheduler = "mediaMaintenanceScheduler")
    void enqueueExpired() {
        for (var session : store.expiredSessions()) {
            try {
                deletion.expire(session.user(), session.id());
            } catch (RuntimeException failure) {
                log.warn("Could not enqueue an expired session for deletion");
            }
        }
    }

    @Scheduled(fixedDelay = 300_000, initialDelay = 60_000, scheduler = "mediaMaintenanceScheduler")
    void closeAbandoned() {
        try {
            transaction.executeWithoutResult(status -> {
                int rounds = store.cancelAbandonedRounds();
                int sessions = store.cancelSessionsOfCancelledRoots();
                if (rounds + sessions > 0) log.info("Cancelled {} abandoned rounds and {} sessions", rounds, sessions);
            });
            store.expireCancelledMedia();
            int batches = store.purgeExpiredObservations();
            if (batches > 0) log.info("Purged {} expired observation batches", batches);
        } catch (RuntimeException failure) {
            log.warn("Could not close abandoned rounds; will retry on next sweep", failure);
        }
    }
}
