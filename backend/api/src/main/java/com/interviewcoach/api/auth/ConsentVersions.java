package com.interviewcoach.api.auth;

/** 처리 동의 항목별 현재 정책 버전. 서버가 동의를 검사하는 곳과 동의 화면(/consents)이 같은 값을 쓴다. */
public final class ConsentVersions {
    public static final String POLICY = "v2.0";
    public static final String RECORDING_STORAGE = "video-storage-gcs-v1";
    /**
     * 외부 언어 분석. v2.1 부터 공고 이미지·글과 이력서 글을 외부 AI 로 읽는 것(면접 사전정보)을 포함한다.
     * 범위가 넓어져 v2.0 동의는 다시 묻는다.
     */
    public static final String EXTERNAL_LLM = "v2.1";

    private ConsentVersions() {
    }

    public static String of(String purpose) {
        return switch (purpose) {
            case "RECORDING_STORAGE" -> RECORDING_STORAGE;
            case "EXTERNAL_LLM" -> EXTERNAL_LLM;
            default -> POLICY;
        };
    }
}
