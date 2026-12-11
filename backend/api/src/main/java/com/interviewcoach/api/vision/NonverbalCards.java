package com.interviewcoach.api.vision;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 지표별 관측 집계 → 비언어 피드백 카드 (docs/spec/evaluation-criteria.md C-3, C-04).
 * <p>
 * 점수를 매기지 않고, 감정을 단정하지 않으며, "몇 번·언제"라는 관측 근거를 문구에 넣는다.
 * 기준값은 아직 검증 전(metric_definitions.validation_status=UNVALIDATED)이라 [임시] 값이다.
 */
final class NonverbalCards {
    /** 얼굴·자세가 이보다 적게 보였으면 그 지표는 판정하지 않는다. */
    static final double MIN_COVERAGE = 0.5;
    /** C-3: 안경 고쳐 쓰기는 5분에 3회 이상일 때만 "잦음". */
    static final double GLASSES_PER_5MIN = 3;
    /** C-3: 미소 비율이 이 이상이면 좋은 점, 이 미만이면 약한 고칠 점. [임시] */
    static final double SMILE_GOOD = 0.15;
    static final double SMILE_LOW = 0.03;

    record Stat(String metricKey, int events, int eventMs, int firstStartMs, int validMs, double coverage) {}
    record Card(String category, String observation, String explanation, String suggestion, String metricKey) {}

    private record Text(String what, String why, String how) {}

    private static final Map<String, Text> HABITS = Map.of(
        "HAND_NEAR_FACE", new Text("얼굴 쪽으로 손이 간", "턱을 괴거나 입·눈 주변을 만지는 동작은 답변에서 시선을 빼앗을 수 있어요.",
            "손은 책상 위나 무릎에 편하게 두고, 설명할 때만 가슴 높이에서 움직여 보세요."),
        "HAIR_TOUCH", new Text("머리를 만진", "머리를 만지는 동작이 반복되면 답변 내용보다 동작이 먼저 보일 수 있어요.",
            "촬영 전에 머리를 정돈하고, 손은 정해 둔 위치로 돌아오게 연습해 보세요."),
        "GLASSES_TOUCH", new Text("안경을 고쳐 쓴", "한두 번은 자연스럽지만 잦으면 산만해 보일 수 있어요.",
            "안경이 흘러내리지 않게 미리 맞추고, 답변 중에는 손을 내려 두세요."),
        "GAZE_AWAY", new Text("시선이 카메라 쪽에서 벗어난", "생각할 때 시선이 떠나는 건 자연스럽지만, 길게 이어지면 자신 없어 보일 수 있어요.",
            "핵심 문장을 말할 때는 카메라 렌즈를 보는 연습을 해 보세요."),
        "HEAD_TURN", new Text("고개가 옆으로 돌아간", "고개가 자주 돌아가면 화면 밖을 보는 것처럼 보일 수 있어요.",
            "화면과 카메라를 가까이 두고, 정면을 기준으로 답해 보세요."),
        "HEAD_DOWN", new Text("고개를 숙인", "고개를 숙이면 얼굴이 가려지고 목소리도 작게 들릴 수 있어요.",
            "메모를 볼 때도 고개보다 눈만 내리고, 말할 때는 다시 정면을 보세요."),
        "HEAD_DIRECTION_CHANGE", new Text("고개를 좌우로 흔든", "고개 움직임 자체는 나쁘지 않지만 잦으면 산만해 보일 수 있어요.",
            "강조할 때만 고개를 끄덕이고, 나머지는 정면을 유지해 보세요."),
        "BODY_SWAY", new Text("몸이 흔들린", "몸이 계속 흔들리면 긴장한 것처럼 보일 수 있어요.",
            "의자 등받이에 허리를 붙이고 두 발을 바닥에 두면 자세가 안정돼요.")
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
                smile(s).ifPresent(cards::add);
                continue;
            }
            Text text = HABITS.get(s.metricKey());
            if (text == null || s.events() == 0) continue;
            if ("GLASSES_TOUCH".equals(s.metricKey()) && s.events() * 300_000.0 / s.validMs() < GLASSES_PER_5MIN) continue;
            cards.add(new Card("NONVERBAL",
                "답변 중 " + text.what() + " 순간이 " + s.events() + "번 있었어요(처음 " + clock(s.firstStartMs()) + ").",
                text.why(), text.how(), s.metricKey()));
        }
        if (!unobserved.isEmpty()) {
            cards.add(new Card("QUALITY", "얼굴이나 손이 화면에 충분히 보이지 않아 일부 동작은 판단하지 않았어요.",
                "가려지거나 화면 밖에 있던 구간은 습관으로 세지 않아요.",
                "얼굴과 어깨가 화면 가운데에 오고, 조명이 얼굴 앞쪽에 있게 맞춰 보세요.", null));
        }
        return cards;
    }

    private static java.util.Optional<Card> smile(Stat s) {
        double ratio = (double) s.eventMs() / s.validMs();
        String percent = Math.round(ratio * 100) + "%";
        if (ratio >= SMILE_GOOD) {
            return java.util.Optional.of(new Card("NONVERBAL", "웃는 표정이 나온 시간이 " + percent + "였어요.",
                "답변 중간중간 나오는 미소는 밝고 편안한 인상을 줄 수 있어요.", "지금처럼 자연스러운 표정을 유지해 보세요.", s.metricKey()));
        }
        if (ratio < SMILE_LOW) {
            return java.util.Optional.of(new Card("NONVERBAL", "웃는 표정이 나온 시간이 " + percent + "로 적었어요.",
                "표정 변화가 적으면 보는 사람에게 다소 딱딱한 인상을 줄 수 있어요.",
                "인사나 마무리 문장에서 가볍게 웃어 보세요.", null));
        }
        return java.util.Optional.empty();
    }

    static String clock(int ms) {
        int seconds = ms / 1000;
        return seconds / 60 + "분 " + seconds % 60 + "초";
    }
}
