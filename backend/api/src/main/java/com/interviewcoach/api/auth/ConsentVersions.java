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
     * 외부 전사 처리. 답변 음성을 외부 AI(Google Gemini API)로 보내 전사 글을 고친다(AI-01 12차).
     * 12-23 GMS 크레딧이 끝나 GMS 를 거치지 않고 Google 무료 등급 키로 직접 보낸다. 받는 곳과 데이터 이용 조건이
     * 달라져(무료 등급은 Google 이 제품 개선에 쓰고 사람이 검토할 수 있음) stt-gemini-gms-v1 동의는 다시 묻는다.
     * vision 입장권(external_stt)이 이 버전을 검사한다.
     */
    public static final String EXTERNAL_STT = "stt-gemini-google-free-v1";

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
