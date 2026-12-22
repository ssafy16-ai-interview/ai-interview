package com.interviewcoach.api.preparation;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Semaphore;

/**
 * 공고 분석(유료 LLM 호출)의 사용 한도. 사용자마다 동시에 1건, 한 시간에 perHour 건, 서버 전체로 동시에 maxConcurrent 건.
 * <p>
 * api 는 운영에서 한 대라 메모리에 둔다. 재시작하면 시간당 횟수가 처음부터 다시 센다.
 */
class PostingAnalysisLimits {
    enum Denial { USER_BUSY, USER_HOURLY, SERVER_BUSY }

    private static final long HOUR_MS = 3_600_000L;
    private final int perHour;
    private final Semaphore server;
    private final Clock clock;
    private final Map<String, Deque<Long>> recent = new HashMap<>();
    private final Set<String> running = new HashSet<>();

    PostingAnalysisLimits(int perHour, int maxConcurrent, Clock clock) {
        this.perHour = perHour;
        this.server = new Semaphore(maxConcurrent);
        this.clock = clock;
    }

    /** 허용하면 null 을 돌려주고 한도를 차지한다. 끝나면 반드시 {@link #release(String)} 를 부른다. */
    synchronized Denial acquire(String user) {
        if (running.contains(user)) return Denial.USER_BUSY;
        long now = clock.millis();
        Deque<Long> times = recent.computeIfAbsent(user, key -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() >= HOUR_MS) times.pollFirst();
        if (times.size() >= perHour) return Denial.USER_HOURLY;
        if (!server.tryAcquire()) return Denial.SERVER_BUSY;
        running.add(user);
        times.addLast(now);
        return null;
    }

    synchronized void release(String user) {
        if (running.remove(user)) server.release();
        Deque<Long> times = recent.get(user);
        if (times != null && times.isEmpty()) recent.remove(user);
    }
}
