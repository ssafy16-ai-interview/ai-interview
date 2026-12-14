package com.interviewcoach.api.vision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 지표별 관측 집계 → 비언어 피드백 카드 (기획서 "피드백 제공 원칙", docs/spec/evaluation-criteria.md C-3).
 * <p>
 * 점수·감점·좋고 나쁨을 말하지 않는다. 몇 번, 모두 몇 초, 처음 언제였는지만 알린다.
 * 기준값은 아직 검증 전(metric_definitions.validation_status=UNVALIDATED)이라 [임시] 값이다.
 */
final class NonverbalCards {
    /** 얼굴·자세가 이보다 적게 보였으면 그 지표는 세지 않는다. */
    static final double MIN_COVERAGE = 0.5;
    /** 안경 고쳐 쓰기는 짧은 손짓과 헷갈리기 쉬워 5분에 3회 이상일 때만 알린다. [임시] */
    static final double GLASSES_PER_5MIN = 3;

    record Stat(String metricKey, int events, int eventMs, int firstStartMs, int validMs, double coverage) {}
    record Card(String category, String observation, String explanation, String suggestion, String metricKey) {}

    /** what은 저장된 옛 카드 문장에서 지표를 찾는 데도 쓰므로(legacyMetricKey) 바꾸지 않는다. */
    private record Text(String what, String how) {}

    private static final String HABIT_PREFIX = "답변 중 ";
    private static final String SMILE_PREFIX = "웃는 표정이 나온 시간";
    private static final String NO_JUDGEMENT = " 횟수와 시간만 센 값이고, 좋고 나쁨을 판단한 결과가 아니에요.";
    private static final String COMPARE = "같은 질문으로 다시 답변하면 이 횟수와 시간을 비교해 볼 수 있어요.";

    private static final Map<String, Text> HABITS = Map.of(
        "HAND_NEAR_FACE", new Text("얼굴 쪽으로 손이 간", "손이 얼굴 가까이 머문 구간을 셌어요."),
        "HAIR_TOUCH", new Text("머리를 만진", "손이 머리 쪽에 머문 구간을 셌어요."),
        "GLASSES_TOUCH", new Text("안경을 고쳐 쓴", "손가락이 콧등·눈 옆에 짧게 닿은 구간을 셌어요."),
        "GAZE_AWAY", new Text("시선이 카메라 쪽에서 벗어난", "시선이 처음 기준 방향에서 벗어난 채 이어진 구간을 셌어요."),
        "HEAD_TURN", new Text("고개가 옆으로 돌아간", "고개가 정면에서 옆으로 돌아간 구간을 셌어요."),
        "HEAD_DOWN", new Text("고개를 숙인", "고개가 아래로 숙여진 구간을 셌어요."),
        "HEAD_DIRECTION_CHANGE", new Text("고개를 좌우로 흔든", "고개 방향이 좌우로 여러 번 바뀐 구간을 셌어요."),
        "BODY_SWAY", new Text("몸이 흔들린", "얼굴 위치가 짧은 시간에 좌우로 여러 번 오간 구간을 셌어요.")
    );

    private NonverbalCards() {
    }

    static List<Card> from(List<Stat> stats) {
        List<Card> cards = new ArrayList<>();
        List<String> unobserved = new ArrayList<>();
        for (Stat s : stats) {
            if ("BROW_DOWN".equals(s.metricKey())) continue;  // C-04: 참고값으로만 기록
            if (s.validMs() <= 0 || s.coverage() < MIN_COVERAGE) {
                if (s.validMs() > 0 || s.events() > 0) unobserved.add(s.metricKey());
                continue;
            }
            if ("SMILE".equals(s.metricKey())) {
                cards.add(smile(s));
                continue;
            }
            Text text = HABITS.get(s.metricKey());
            if (text == null || s.events() == 0) continue;
            if ("GLASSES_TOUCH".equals(s.metricKey()) && s.events() * 300_000.0 / s.validMs() < GLASSES_PER_5MIN) continue;
            cards.add(new Card("NONVERBAL",
                HABIT_PREFIX + text.what() + " 순간이 " + s.events() + "번, 모두 " + seconds(s.eventMs())
                    + " 있었어요(처음 " + clock(s.firstStartMs()) + ").",
                text.how() + NO_JUDGEMENT, COMPARE, s.metricKey()));
        }
        if (!unobserved.isEmpty()) {
            cards.add(new Card("QUALITY", "얼굴이나 손이 화면에 충분히 보이지 않아 일부 동작은 세지 않았어요.",
                "가려지거나 화면 밖에 있던 구간은 횟수에 넣지 않아요.",
                "얼굴과 어깨가 화면 가운데에 오고, 조명이 얼굴 앞쪽에 있게 맞추면 더 많이 셀 수 있어요.", null));
        }
        return cards;
    }

    /**
     * metric_id 없이 저장된 옛 비언어 카드의 지표. 옛 문장과 새 문장 모두 같은 앞부분으로 시작한다.
     * 모르는 문장이면 null.
     */
    static String legacyMetricKey(String observation) {
        if (observation == null) return null;
        if (observation.startsWith(SMILE_PREFIX)) return "SMILE";
        for (var habit : HABITS.entrySet()) {
            if (observation.startsWith(HABIT_PREFIX + habit.getValue().what() + " 순간")) return habit.getKey();
        }
        return null;
    }

    private static Card smile(Stat s) {
        String percent = Math.round((double) s.eventMs() / s.validMs() * 100) + "%";
        return new Card("NONVERBAL",
            SMILE_PREFIX + "은 모두 " + seconds(s.eventMs()) + ", 얼굴이 보인 시간의 " + percent + "였어요.",
            "입꼬리가 올라간 표정이 이어진 시간을 셌어요." + NO_JUDGEMENT, COMPARE, s.metricKey());
    }

    static String seconds(int ms) {
        return Math.round(ms / 100.0) / 10.0 + "초";
    }

    static String clock(int ms) {
        int seconds = ms / 1000;
        return seconds / 60 + "분 " + seconds % 60 + "초";
    }
}
