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
            int[] closed = transaction.execute(status ->
                new int[] {store.cancelAbandonedRounds(), store.cancelSessionsOfCancelledRoots()});
            int media = store.expireCancelledMedia();
            int batches = store.purgeExpiredObservations();
            // 정리 결과는 커밋이 끝난 뒤 한 줄로 남긴다. 무엇이 바뀌었는지 운영 로그만으로 확인할 수 있어야 한다.
            if (closed[0] > 0 || closed[1] > 0 || media > 0 || batches > 0) {
                log.info("Retention sweep: cancelled {} rounds and {} sessions, expired {} cancelled media, "
                    + "purged {} observation batches", closed[0], closed[1], media, batches);
            }
        } catch (RuntimeException failure) {
            log.warn("Could not close abandoned rounds; will retry on next sweep", failure);
        }
    }
}
