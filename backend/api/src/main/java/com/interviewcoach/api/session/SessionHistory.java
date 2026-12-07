package com.interviewcoach.api.session;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
class SessionHistory {
    private static final Set<String> STATUSES = Set.of("ACTIVE", "COMPLETED", "CANCELLED");
    private final SessionMapper sessions;

    SessionHistory(SessionMapper sessions) {
        this.sessions = sessions;
    }

    record Entry(String id, String status, Instant created_at, Instant ended_at, int round_count, int ready_round_count,
                 String title) {}
    record Page(List<Entry> items, String next_cursor) {}
    private record Cursor(LocalDateTime at, String id) {}

    Page list(String user, String cursor, String pageSize, String status, String from, String to) {
        try {
            int limit = Integer.parseInt(pageSize);
            if (limit < 1 || limit > 100 || (status != null && !STATUSES.contains(status))) throw invalid();
            LocalDateTime after = utc(from);
            LocalDateTime before = utc(to);
            if (after != null && before != null && !after.isBefore(before)) throw invalid();
            Cursor position = decode(cursor);
            var rows = sessions.history(user, status, after, before, position.at(), position.id(), limit + 1);
            var items = rows.stream().limit(limit).map(row -> new Entry(row.id(), row.status(),
                timestamp(row.createdAt()), timestamp(row.endedAt()), row.roundCount(), row.readyRoundCount(), row.title())).toList();
            return new Page(items, rows.size() > limit ? encode(items.getLast()) : null);
        } catch (IllegalArgumentException | DateTimeException ex) {
            throw invalid();
        }
    }

    private static String encode(Entry entry) {
        return Base64.getUrlEncoder().withoutPadding()
            .encodeToString((entry.created_at() + "|" + entry.id()).getBytes(StandardCharsets.US_ASCII));
    }

    private static Cursor decode(String cursor) {
        if (cursor == null) return new Cursor(null, null);
        if (cursor.length() > 128) throw invalid();
        String[] parts = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.US_ASCII).split("\\|", -1);
        if (parts.length != 2 || !UUID.fromString(parts[1]).toString().equals(parts[1])) throw invalid();
        return new Cursor(utc(parts[0]), parts[1]);
    }

    private static LocalDateTime utc(String value) {
        if (value == null) return null;
        LocalDateTime at = LocalDateTime.ofInstant(Instant.parse(value), ZoneOffset.UTC);
        if (at.getYear() < 1000 || at.getYear() > 9999) throw invalid();
        return at;
    }

    private static Instant timestamp(LocalDateTime value) {
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    private static SessionService.Failure invalid() {
        return new SessionService.Failure(400, "INVALID_QUERY", "면접 기록 조회 조건을 확인해 주세요.", Map.of());
    }
}
