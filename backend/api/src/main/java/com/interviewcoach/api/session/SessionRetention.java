package com.interviewcoach.api.session;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class SessionRetention {
    private static final Logger log = LoggerFactory.getLogger(SessionRetention.class);
    private final SessionDeletionMapper store;
    private final SessionDeletion deletion;

    SessionRetention(SessionDeletionMapper store, SessionDeletion deletion) {
        this.store = store;
        this.deletion = deletion;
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
}
