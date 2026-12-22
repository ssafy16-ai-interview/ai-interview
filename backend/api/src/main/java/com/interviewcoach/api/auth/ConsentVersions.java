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
    /**
     * 외부 전사 처리. 답변 음성을 외부 AI(SSAFY GMS 경유 Google Gemini)로 보내 전사 글을 고친다(AI-01 12차).
     * 예전 동의(v2.0)는 무엇을 보내는지 설명 없이 받은 것이라 다시 묻는다. vision 입장권(external_stt)이 이 버전을 검사한다.
     */
    public static final String EXTERNAL_STT = "stt-gemini-gms-v1";

    private ConsentVersions() {
    }

    public static String of(String purpose) {
        return switch (purpose) {
            case "RECORDING_STORAGE" -> RECORDING_STORAGE;
            case "EXTERNAL_LLM" -> EXTERNAL_LLM;
            case "EXTERNAL_STT" -> EXTERNAL_STT;
            default -> POLICY;
        };
    }
}
