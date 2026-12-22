package com.interviewcoach.worker.preparation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 사용자가 고른 질문 유형과 개수. 유형마다 몇 개를 만들지(quota) 정한다.
 * 유형·개수를 보내지 않은 예전 요청은 직무 질문 3개({@link #LEGACY})로 다룬다(#78 과 같은 결과).
 */
record QuestionPlan(List<Type> types, int count, Map<Type, Integer> quotas) {
    static final int MIN_COUNT = 1;
    static final int MAX_COUNT = 8;
    static final int DEFAULT_COUNT = 5;

    /** code 는 api·화면과 같은 이름이다. 선언 순서가 질문을 보여 주는 순서(실제 면접 흐름)다. */
    enum Type {
        INTRO("intro", "자기소개"),
        COMPANY("company", "회사·지원동기"),
        JOB("job", "직무"),
        PERSONALITY("personality", "인성"),
        PRESSURE("pressure", "압박");

        final String code;
        final String label;

        Type(String code, String label) {
            this.code = code;
            this.label = label;
        }

        static Type of(String code) {
            if (code == null) return null;
            String value = code.strip().toLowerCase(Locale.ROOT);
            for (Type type : values()) {
                if (type.code.equals(value)) return type;
            }
            return null;
        }
    }

    /** 개수가 유형 수로 나누어떨어지지 않으면 남는 몫을 이 순서로 준다. 공고에 묶이는 직무 질문을 먼저 늘린다. */
    private static final List<Type> REMAINDER_ORDER =
        List.of(Type.JOB, Type.COMPANY, Type.PERSONALITY, Type.PRESSURE, Type.INTRO);
    /** REMAINDER_ORDER 다음에 만들어야 한다(정적 필드는 적은 순서로 채워진다). */
    static final QuestionPlan LEGACY = of(List.of("job"), 3);

    /** 알 수 없는 유형은 버리고, 비었으면 직무만. 개수는 1~8 로 자른다. */
    static QuestionPlan of(List<String> codes, Integer requestedCount) {
        List<Type> types = new ArrayList<>();
        if (codes != null) {
            for (String code : codes) {
                Type type = Type.of(code);
                if (type != null && !types.contains(type)) types.add(type);
            }
        }
        if (types.isEmpty()) types.add(Type.JOB);
        types.sort(null);
        int count = requestedCount == null ? DEFAULT_COUNT : Math.clamp(requestedCount, MIN_COUNT, MAX_COUNT);
        Map<Type, Integer> quotas = new EnumMap<>(Type.class);
        for (Type type : types) quotas.put(type, count / types.size());
        int rest = count % types.size();
        for (Type type : REMAINDER_ORDER) {
            if (rest == 0) break;
            if (quotas.containsKey(type)) {
                quotas.merge(type, 1, Integer::sum);
                rest--;
            }
        }
        quotas.values().removeIf(quota -> quota == 0);
        return new QuestionPlan(List.copyOf(types), count, Collections.unmodifiableMap(quotas));
    }

    /** 예전 요청(유형·개수 없음)이면 LEGACY. */
    static QuestionPlan from(List<String> codes, Integer count) {
        return (codes == null || codes.isEmpty()) && count == null ? LEGACY : of(codes, count);
    }

    int quota(Type type) {
        return quotas.getOrDefault(type, 0);
    }

    /** 모델에 줄 지시: "직무 2개, 회사·지원동기 1개" 처럼. 개수가 0 인 유형은 빼고, 보여 줄 순서대로. */
    String describe() {
        StringBuilder out = new StringBuilder();
        quotas.forEach((type, quota) -> {
            if (!out.isEmpty()) out.append(", ");
            out.append(type.code).append('(').append(type.label).append(") ").append(quota).append("개");
        });
        return out.toString();
    }
}
