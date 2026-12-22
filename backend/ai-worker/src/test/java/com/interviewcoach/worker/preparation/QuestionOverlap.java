package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 측정 리포트용: 한 응답의 질문끼리 겹치는 쌍과 같은 주제 반복을 센다. 서비스 동작에는 쓰지 않는다.
 * 주제는 면접에서 흔히 겹치는 것만 낱말로 묶었다(지원 동기, 의견 충돌 등). 낱말이 달라도 뜻이 같은 질문은
 * 못 잡을 수 있으므로 사람 평가 CSV 와 같이 본다.
 */
final class QuestionOverlap {
    static final Map<String, List<String>> TOPICS = new LinkedHashMap<>();

    static {
        TOPICS.put("지원동기", List.of("지원 동기", "지원동기", "지원한 이유", "지원하신 이유", "지원하게 된", "지원 계기", "지원한 계기",
            "지원하신 계기", "선택한 이유", "고른 이유", "고른 계기", "선택한 계기"));
        TOPICS.put("의견충돌", List.of("의견 충돌", "의견이 충돌", "의견이 달", "의견 차이", "의견이 맞지", "갈등", "이견", "의견을 조율"));
        TOPICS.put("실패", List.of("실패"));
        TOPICS.put("강점", List.of("장점", "강점"));
        TOPICS.put("약점", List.of("단점", "약점", "부족한 점"));
        TOPICS.put("스트레스", List.of("스트레스", "압박감"));
        TOPICS.put("입사후", List.of("입사 후", "입사한다면", "입사하면", "포부", "5년 후", "커리어 목표"));
        TOPICS.put("리더십", List.of("리더", "주도"));
    }

    static final double SIMILAR_F1 = 0.6;

    private QuestionOverlap() {
    }

    static String topic(String question) {
        String text = question.replace(" ", "");
        for (var entry : TOPICS.entrySet()) {
            for (String word : entry.getValue()) if (text.contains(word.replace(" ", ""))) return entry.getKey();
        }
        return null;
    }

    /** 주제가 같거나 글자 2-gram F1 이 0.6 이상인 질문 쌍 수. */
    static int duplicatePairs(List<Question> questions) {
        int pairs = 0;
        for (int i = 0; i < questions.size(); i++) {
            for (int j = i + 1; j < questions.size(); j++) {
                String a = questions.get(i).question();
                String b = questions.get(j).question();
                String ta = topic(a);
                boolean sameTopic = ta != null && ta.equals(topic(b));
                double f1 = PostingAnalysisSmokeTest.bigramF1(PostingAnalysisValidator.normalize(a),
                    PostingAnalysisValidator.normalize(b));
                if (sameTopic || f1 >= SIMILAR_F1) pairs++;
            }
        }
        return pairs;
    }

    /** 주제별 반복 수(같은 주제 질문 수 − 1, 1개뿐이면 뺀다). */
    static Map<String, Integer> repeatedTopics(List<Question> questions) {
        Map<String, Integer> counts = new TreeMap<>();
        for (Question q : questions) {
            String topic = topic(q.question());
            if (topic != null) counts.merge(topic, 1, Integer::sum);
        }
        Map<String, Integer> repeats = new TreeMap<>();
        counts.forEach((topic, n) -> {
            if (n > 1) repeats.put(topic, n - 1);
        });
        return repeats;
    }
}
