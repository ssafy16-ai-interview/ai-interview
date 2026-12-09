package com.interviewcoach.api.session;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class SessionDeletion {
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9._:-]{1,128}");
    private final SessionMapper users;
    private final SessionDeletionMapper store;
    private final JsonMapper json;

    SessionDeletion(SessionMapper users, SessionDeletionMapper store, JsonMapper json) {
        this.users = users;
        this.store = store;
        this.json = json;
    }

    public record Accepted(String job_id, String status_url) {}
    record Status(String id, String status, JsonNode stages) {}

    @Transactional
    Accepted request(String user, String session, String key) {
        validKey(key);
        checkId(session);
        if (users.lockUser(user) == null) throw missing();
        var previous = store.forSession(session, user);
        if (previous != null) return accepted(previous.id());
        if (store.lockOwned(session, user) == null) throw missing();
        return enqueue(user, session);
    }

    @Transactional
    public void expire(String user, String session) {
        if (users.lockUser(user) != null && store.lockExpired(session, user) != null) enqueue(user, session);
    }

    private Accepted enqueue(String user, String session) {
        String job = UUID.randomUUID().toString();
        store.markDeleting(session);
        store.cancelActive(session);
        store.enqueue(job, user, session);
        store.tombstone(UUID.randomUUID().toString(), job, session);
        return accepted(job);
    }

    @Transactional
    public Accepted requestAccount(String user, String key) {
        validKey(key);
        if (users.lockUser(user) == null) throw missing();
        String job = UUID.randomUUID().toString();
        for (String session : store.accountSessions(user)) {
            request(user, session, "account-" + job);
        }
        store.markAccountDeleting(user);
        store.revoke(user);
        store.enqueueAccount(job, user);
        store.accountTombstone(UUID.randomUUID().toString(), job, user);
        return new Accepted(job, null);
    }

    @Transactional(readOnly = true)
    Status status(String user, String id) {
        checkId(id);
        var job = store.ownedJob(id, user);
        if (job == null) throw missing();
        return new Status(job.id(), job.status(), json.readTree(job.progress()));
    }

    private static Accepted accepted(String id) {
        return new Accepted(id, "/api/v1/deletion-jobs/" + id);
    }

    private static void validKey(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new SessionService.Failure(422, "INVALID_INPUT", "삭제 요청 키를 확인해 주세요.", Map.of());
        }
    }

    private static void checkId(String id) {
        if (id.length() != 36) throw missing();
        try {
            if (!UUID.fromString(id).toString().equals(id)) throw missing();
        } catch (IllegalArgumentException ex) {
            throw missing();
        }
    }

    private static SessionService.Failure missing() {
        return new SessionService.Failure(404, "NOT_FOUND", "면접 기록을 찾을 수 없어요.", Map.of());
    }
}
