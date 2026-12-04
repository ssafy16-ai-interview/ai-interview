package com.interviewcoach.worker.feedback;

/**
 * 확정 전사의 발화 구간 하나. id 는 DB transcript span id 이고, 시각은 답변 시작 기준 ms 다.
 */
public record TranscriptSpan(String id, int startMs, int endMs, String text) {
    public TranscriptSpan {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("span id 가 비었다");
        }
        if (startMs < 0 || endMs <= startMs) {
            throw new IllegalArgumentException("span 시각이 잘못됐다: " + startMs + "~" + endMs);
        }
        text = text == null ? "" : text.strip();
    }

    public int durationMs() {
        return endMs - startMs;
    }
}
