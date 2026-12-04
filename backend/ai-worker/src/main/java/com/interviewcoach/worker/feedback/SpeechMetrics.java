package com.interviewcoach.worker.feedback;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 평가 기준 B(말하기) 지표. 모두 코드가 전사에서 계산한다. LLM 은 이 숫자를 받아 설명만 쓴다.
 *
 * @param speakingMs        발화 구간 길이의 합
 * @param syllablesPerMin   한글 음절 수 ÷ 발화 시간(분). 발화가 없으면 null(관측 못 함)
 * @param fillersPerMin     군말 수 ÷ 발화 시간(분). 발화가 없으면 null
 * @param fillerCount       군말 수
 * @param syllableCount     한글 음절 수(말 속도의 분자)
 * @param longSilences      구간 사이 침묵이 LONG_SILENCE_MS 이상인 곳(시작·끝 ms)
 */
public record SpeechMetrics(int speakingMs, Double syllablesPerMin, Double fillersPerMin, int fillerCount,
                            List<int[]> longSilences, int syllableCount) {

    public static final int LONG_SILENCE_MS = 3000; // 평가 기준 B 의 시작값 [임시]

    /**
     * 군말 목록 [임시]. 평가 기준 B 는 "STT 결과를 보고 정함"이라 시작값만 둔다.
     * "그·저·뭐·막"은 "그 프로젝트", "저 혼자"처럼 보통 단어로도 쓰여 오탐이 커서 뺐다.
     */
    static final Set<String> FILLERS = Set.of("음", "어", "아", "음음", "어어", "으음");

    private static final Pattern HANGUL = Pattern.compile("[가-힣]");
    private static final Pattern WORD = Pattern.compile("[가-힣]+");

    public static SpeechMetrics of(List<TranscriptSpan> spans) {
        int speakingMs = 0;
        int syllables = 0;
        int fillers = 0;
        List<int[]> silences = new ArrayList<>();
        TranscriptSpan prev = null;
        for (TranscriptSpan s : spans) {
            speakingMs += s.durationMs();
            syllables += count(HANGUL.matcher(s.text()));
            Matcher w = WORD.matcher(s.text());
            while (w.find()) {
                if (FILLERS.contains(w.group())) {
                    fillers++;
                }
            }
            if (prev != null && s.startMs() - prev.endMs() >= LONG_SILENCE_MS) {
                silences.add(new int[] {prev.endMs(), s.startMs()});
            }
            prev = s;
        }
        if (speakingMs == 0) {
            return new SpeechMetrics(0, null, null, 0, List.of(), 0);
        }
        double minutes = speakingMs / 60000.0;
        return new SpeechMetrics(speakingMs, round1(syllables / minutes), round1(fillers / minutes), fillers,
            List.copyOf(silences), syllables);
    }

    private static int count(Matcher m) {
        int n = 0;
        while (m.find()) {
            n++;
        }
        return n;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
