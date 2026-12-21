package com.interviewcoach.worker.feedback;

import com.interviewcoach.common.speech.SpeechMetrics;

import com.interviewcoach.worker.feedback.LanguageFeedback.Card;
import com.interviewcoach.worker.feedback.LanguageFeedback.Followup;
import com.interviewcoach.worker.feedback.LanguageFeedback.RubricResult;
import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * LLM 응답을 서비스 규칙에 맞게 거른다.
 * <ul>
 *   <li>입력에 없던 span id 는 버린다(LLM 이 만든 근거 ID 를 쓰지 않는다).</li>
 *   <li>평가 지시처럼 보이는 발화(PromptGuard)는 근거로 인정하지 않는다.</li>
 *   <li>근거가 없는 판정은 미충족이 아니라 판정 불가(UNDETERMINED)로 둔다(평가 기준 A).</li>
 *   <li>빠진 항목은 판정 불가, 모르는 항목은 버린다.</li>
 *   <li>카드 우선순위와 꼬리질문 대상은 코드가 정한다(A-3).</li>
 * </ul>
 */
public final class FeedbackValidator {

    static final int MAX_CARDS = 5;
    static final int MAX_TEXT = 2000; // followup_candidates.text 길이 제한과 같다

    private static final Pattern QUESTION_SEPARATORS = Pattern.compile("[\\p{P}\\p{Z}\\s]+");

    private FeedbackValidator() {
    }

    public static LanguageFeedback validate(LlmFeedback raw, List<TranscriptSpan> spans, SpeechMetrics metrics,
                                            String promptVersion, String model, String originalQuestion) {
        Map<String, TranscriptSpan> byId = new LinkedHashMap<>();
        // 평가자에게 내리는 지시처럼 보이는 발화는 근거로 쓰지 않는다(PromptGuard)
        spans.stream().filter(s -> !PromptGuard.suspicious(s.text())).forEach(s -> byId.put(s.id(), s));
        LlmFeedback r = raw == null ? new LlmFeedback(List.of(), "", List.of(), List.of()) : raw;

        Map<RubricKey, RubricResult> rubric = new EnumMap<>(RubricKey.class);
        Map<RubricKey, String> questions = new EnumMap<>(RubricKey.class);
        String original = comparableQuestion(originalQuestion);
        for (LlmFeedback.Rubric item : nullSafe(r.rubric())) {
            RubricKey key = parseKey(item.key());
            if (key == null || rubric.containsKey(key)) {
                continue;
            }
            List<String> ids = knownIds(item.evidenceSpanIds(), byId);
            Verdict verdict = parseVerdict(item.verdict());
            if (ids.isEmpty()) {
                verdict = Verdict.UNDETERMINED;
            }
            rubric.put(key, new RubricResult(key, verdict, ids, clean(item.reason())));
            String question = clip(clean(item.followupQuestion()));
            String comparable = comparableQuestion(question);
            if (!comparable.isEmpty() && !comparable.equals(original)) {
                questions.put(key, question);
            }
        }
        List<RubricResult> results = new ArrayList<>();
        for (RubricKey key : RubricKey.values()) {
            results.add(rubric.getOrDefault(key, new RubricResult(key, Verdict.UNDETERMINED, List.of(), "")));
        }

        List<Card> cards = new ArrayList<>();
        for (LlmFeedback.Item item : nullSafe(r.items())) {
            String obs = clean(item.observation());
            String exp = clean(item.explanation());
            String sug = clean(item.suggestion());
            if (obs.isEmpty() || exp.isEmpty() || sug.isEmpty()) {
                continue; // feedback_items 는 세 칸 모두 비면 안 된다
            }
            List<TranscriptSpan> evidence = knownIds(item.evidenceSpanIds(), byId).stream().map(byId::get).toList();
            cards.add(new Card(cards.size() + 1, obs, exp, sug, evidence));
            if (cards.size() == MAX_CARDS) {
                break;
            }
        }

        List<String> strengths = nullSafe(r.strengths()).stream().map(FeedbackValidator::clean)
            .filter(s -> !s.isEmpty()).toList();
        return new LanguageFeedback(RubricKey.VERSION, promptVersion, model, results, clean(r.summary()),
            strengths, cards, pickFollowup(results, questions), metrics);
    }

    /** A-3: 우선순위(RubricKey 선언 순서)가 가장 높은 미충족, 없으면 부분 항목의 질문. */
    static Followup pickFollowup(List<RubricResult> results, Map<RubricKey, String> questions) {
        for (Verdict wanted : List.of(Verdict.UNMET, Verdict.PARTIAL)) {
            for (RubricResult res : results) {
                if (res.verdict() == wanted && questions.containsKey(res.key())) {
                    String why = res.key().label() + " 항목이 " + (wanted == Verdict.UNMET ? "미충족" : "부분 충족");
                    return new Followup(res.key(), questions.get(res.key()), why);
                }
            }
        }
        return null;
    }

    private static List<String> knownIds(List<String> ids, Map<String, TranscriptSpan> byId) {
        return nullSafe(ids).stream().filter(Objects::nonNull).map(String::strip).filter(byId::containsKey)
            .distinct().toList();
    }

    private static RubricKey parseKey(String key) {
        if (key == null) {
            return null;
        }
        try {
            return RubricKey.valueOf(key.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Verdict parseVerdict(String verdict) {
        if (verdict == null) {
            return Verdict.UNDETERMINED;
        }
        try {
            return Verdict.valueOf(verdict.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return Verdict.UNDETERMINED;
        }
    }

    private static String comparableQuestion(String question) {
        String normalized = Normalizer.normalize(clean(question), Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        return QUESTION_SEPARATORS.matcher(normalized).replaceAll("");
    }

    private static String clean(String s) {
        return s == null ? "" : s.strip();
    }

    private static String clip(String s) {
        return s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT);
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
