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
    /**
     * 공고 이미지가 있으면 옮겨 적기에 시간 대부분을 쓴다. 1425x1888 캡처는 질문 5개에 21.9~22.3초, 8개에 24.6초였고
     * (docs/research, 12-22) 모델 호출 제한이 25초라 이미지 요청은 5개까지만 만든다.
     */
    static final int MAX_IMAGE_COUNT = 5;
    /** 검토 단계에 줄 여분 후보 수와 후보 상한. 글 8개 요청은 9.0초였고(1차 실측) 11개면 약 11.5초로 추정한다. */
    static final int REVIEW_SPARE = 3;
    static final int MAX_CANDIDATES = 11;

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
        return of(codes, requestedCount, false);
    }

    /** hasImages 면 개수를 {@link #MAX_IMAGE_COUNT} 까지로 자른다. */
    static QuestionPlan of(List<String> codes, Integer requestedCount, boolean hasImages) {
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
        if (hasImages) count = Math.min(count, MAX_IMAGE_COUNT);
        return new QuestionPlan(List.copyOf(types), count, distribute(types, count));
    }

    private static Map<Type, Integer> distribute(List<Type> types, int count) {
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
        return Collections.unmodifiableMap(quotas);
    }

    /** 예전 요청(유형·개수 없음)이면 LEGACY. */
    static QuestionPlan from(List<String> codes, Integer count) {
        return from(codes, count, false);
    }

    static QuestionPlan from(List<String> codes, Integer count, boolean hasImages) {
        return (codes == null || codes.isEmpty()) && count == null ? LEGACY : of(codes, count, hasImages);
    }

    /**
     * 검증에서 버릴 몫을 메우려고 모델에는 조금 더 달라고 한다. 이미지 요청은 시간이 빠듯해 1개, 글은 5개 이상이면 2개.
     * 더 만든 몫도 같은 순서(직무 먼저)로 유형에 나눈다. 예전 요청(LEGACY)은 v1 과 같게 더 달라고 하지 않는다.
     */
    QuestionPlan withSpares(boolean hasImages) {
        return withSpares(hasImages, false);
    }

    /**
     * reviewing(검토 단계가 고른다)이면 글 요청은 요청 수 + 3개(최대 {@link #MAX_CANDIDATES})를 만들어 검토가 고를 몫을
     * 둔다. 이미지 요청은 옮겨 적기에 시간을 다 써서(5개 21.9~22.3초) 검토가 있어도 여분 1개만 둔다.
     */
    QuestionPlan withSpares(boolean hasImages, boolean reviewing) {
        if (this == LEGACY) return this;
        int spare = hasImages ? 1 : reviewing ? REVIEW_SPARE : count >= DEFAULT_COUNT ? 2 : 1;
        int total = hasImages ? count + spare : Math.min(count + spare, Math.max(count, MAX_CANDIDATES));
        return new QuestionPlan(types, total, distribute(types, total));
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
