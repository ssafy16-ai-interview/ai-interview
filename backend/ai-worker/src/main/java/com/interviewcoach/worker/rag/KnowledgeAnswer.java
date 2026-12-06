package com.interviewcoach.worker.rag;

import java.util.List;

/**
 * 지식 질문 하나에 대한 답변. chat_messages(response_mode·prompt_version·retrieval_snapshot)와
 * chat_citations(chunk_id·excerpt) 에 그대로 옮길 수 있는 모양이다.
 *
 * @param mode          GROUNDED 면 citations 가 1개 이상이다. 아니면 NO_EVIDENCE 이고 citations 가 비어 있다.
 * @param reason        NO_EVIDENCE 가 된 이유(GROUNDED 면 null)
 * @param retrievedIds  이번에 실제로 검색된 청크 ID (retrieval_snapshot 용)
 * @param proposedCitationCount 모델이 낸 인용 수(검증 전). citations 수와의 차이가 버린 인용 수다(인용 정확도 감시용)
 */
public record KnowledgeAnswer(KnowledgeRetriever.Mode mode, String content, List<KnowledgeRetriever.Citation> citations,
                              NoEvidenceReason reason, List<String> retrievedIds, int topK, double threshold,
                              int proposedCitationCount, String promptVersion, String model) {

    public enum NoEvidenceReason {
        /** 임계값 이상인 청크가 없다(LLM 을 부르지 않음) */
        NO_RETRIEVAL,
        /** 검색은 됐지만 모델이 자료가 질문에 답하지 않는다고 판단 */
        NOT_ANSWERED_BY_MATERIAL,
        /** 모델이 낸 인용이 검색 결과·원문과 하나도 맞지 않음 */
        NO_VERIFIED_CITATION
    }

    public KnowledgeAnswer {
        citations = List.copyOf(citations);
        retrievedIds = List.copyOf(retrievedIds);
        if (mode == KnowledgeRetriever.Mode.GROUNDED && (citations.isEmpty() || reason != null)) {
            throw new IllegalArgumentException("GROUNDED 답변은 검증된 인용이 1개 이상이고 이유가 없어야 한다");
        }
        if (mode == KnowledgeRetriever.Mode.NO_EVIDENCE && (!citations.isEmpty() || reason == null)) {
            throw new IllegalArgumentException("NO_EVIDENCE 답변은 인용이 없고 이유가 있어야 한다");
        }
    }
}
