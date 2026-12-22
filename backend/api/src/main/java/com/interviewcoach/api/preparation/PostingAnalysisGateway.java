package com.interviewcoach.api.preparation;

/** 공고 분석 요청 본문(JSON)을 ai-worker 에 보내고 답 본문을 받는다. 기다리는 시간이 지나면 null. */
@FunctionalInterface
interface PostingAnalysisGateway {
    byte[] send(byte[] body);
}
