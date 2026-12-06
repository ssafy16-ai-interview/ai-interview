package com.interviewcoach.worker.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 임베딩으로 씨앗 지식 6개의 검색 품질(질문 10개의 1위·3위 안 적중)을 잰다.
 * 주의: SimpleVectorStore 는 메타데이터까지 붙여 임베딩해서 운영(Qdrant, 본문만)과 점수가 다르다.
 * 임계값 판단은 QdrantThresholdSmokeTest 로 한다.
 * 유료 호출이라 RUN_RAG_SMOKE=true 일 때만 돈다. 예:
 * OPENAI_API_KEY=... OPENAI_BASE_URL=https://gms.ssafy.io/gmsapi/api.openai.com/v1 EMBEDDING_MODEL=text-embedding-3-small
 */
@EnabledIfEnvironmentVariable(named = "RUN_RAG_SMOKE", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.embedding=openai",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.base-url=${OPENAI_BASE_URL:https://api.openai.com}",
    "spring.ai.openai.embedding.options.model=${EMBEDDING_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class KnowledgeSmokeTest {
    @Autowired
    EmbeddingModel embedding;

    static final Map<String, String> QUERIES = new LinkedHashMap<>();

    static {
        QUERIES.put("팀 프로젝트 경험을 말할 때 제가 한 일을 어떻게 드러내나요?", "experience-star");
        QUERIES.put("STAR 기법이 뭔가요?", "experience-star");
        QUERIES.put("결과에 숫자가 없으면 어떻게 하죠?", "experience-star");
        QUERIES.put("답변을 두괄식으로 하는 방법", "answer-structure");
        QUERIES.put("답변은 몇 분 정도가 적당한가요?", "answer-structure");
        QUERIES.put("면접관이 계속 추가 질문을 하면 어떻게 대답해야 하나요?", "followup-questions");
        QUERIES.put("말할 때 음 어 소리를 너무 많이 내요", "speaking");
        QUERIES.put("긴장하면 말이 빨라집니다", "speaking");
        QUERIES.put("화상 면접에서 카메라를 봐야 하나요 화면을 봐야 하나요?", "nonverbal");
        QUERIES.put("이 회사에 왜 지원했는지 어떻게 답하죠?", "motivation");
    }

    @Test
    void seedKnowledgeRetrievalQuality() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        int chunks = 0;
        long t0 = System.nanoTime();
        for (String name : RagTest.SEED) {
            chunks += indexer.index(RagTest.seed(name)).size();
        }
        long indexMs = (System.nanoTime() - t0) / 1_000_000;
        KnowledgeRetriever retriever = new KnowledgeRetriever(store, 3, 0.0);
        int top1 = 0;
        int top3 = 0;
        long q0 = System.nanoTime();
        for (var e : QUERIES.entrySet()) {
            List<String> docs = retriever.search(e.getKey()).hits().stream().map(KnowledgeRetriever.Hit::documentId).toList();
            top1 += !docs.isEmpty() && docs.get(0).equals(e.getValue()) ? 1 : 0;
            top3 += docs.contains(e.getValue()) ? 1 : 0;
            System.out.println("RAG_SMOKE q=" + e.getKey() + " expected=" + e.getValue() + " got=" + docs);
        }
        long queryMs = (System.nanoTime() - q0) / 1_000_000 / QUERIES.size();
        System.out.println("RAG_SMOKE chunks=" + chunks + " index_ms=" + indexMs + " query_ms_avg=" + queryMs
            + " top1=" + top1 + "/" + QUERIES.size() + " top3=" + top3 + "/" + QUERIES.size());
        assertThat(top3).isPositive();
    }

    /** 면접과 무관한 질문. 검색 근거가 없어야(NO_EVIDENCE) 한다. */
    static final List<String> OFF_TOPIC = List.of(
        "오늘 서울 날씨 어때요?", "김치찌개 맛있게 끓이는 법 알려주세요", "파이썬 리스트 정렬하는 방법",
        "비트코인 지금 사도 될까요?", "다음 주 프로야구 경기 일정", "고양이가 밥을 안 먹어요");

    /** 관련·무관 질문의 1위 유사도를 찍어 NO_EVIDENCE 임계값을 정한다(임계값 0 으로 검색). */
    @Test
    void thresholdCalibration() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        for (String name : RagTest.SEED) {
            indexer.index(RagTest.seed(name));
        }
        KnowledgeRetriever retriever = new KnowledgeRetriever(store, 1, 0.0);
        double minOn = 1;
        double maxOff = 0;
        for (String q : QUERIES.keySet()) {
            double sc = retriever.search(q).hits().get(0).score();
            minOn = Math.min(minOn, sc);
            System.out.println("RAG_THRESHOLD on  " + String.format("%.4f", sc) + " " + q);
        }
        for (String q : OFF_TOPIC) {
            double sc = retriever.search(q).hits().get(0).score();
            maxOff = Math.max(maxOff, sc);
            System.out.println("RAG_THRESHOLD off " + String.format("%.4f", sc) + " " + q);
        }
        System.out.println("RAG_THRESHOLD min_on=" + String.format("%.4f", minOn) + " max_off=" + String.format("%.4f", maxOff));
        assertThat(minOn).isPositive();
    }

    /** 면접 주변이지만 씨앗 지식에 없는 질문. 임계값 0.29 아래로 떨어지는지 본다. */
    static final List<String> NEAR_TOPIC = List.of(
        "연봉 협상은 어떻게 해야 하나요?", "면접 복장은 정장이어야 하나요?", "자기소개서 첨삭해 주세요",
        "이력서에 프로젝트를 어떻게 적나요?", "면접 전날 긴장돼서 잠이 안 와요", "합격 발표는 보통 언제 나오나요?");

    @Test
    void nearTopicAgainstThreshold() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        for (String name : RagTest.SEED) {
            indexer.index(RagTest.seed(name));
        }
        KnowledgeRetriever retriever = new KnowledgeRetriever(store, 1, 0.0);
        for (String q : NEAR_TOPIC) {
            KnowledgeRetriever.Hit h = retriever.search(q).hits().get(0);
            System.out.println("RAG_NEAR " + String.format("%.4f", h.score()) + " "
                + (h.score() >= KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL ? "GROUNDED" : "NO_EVIDENCE")
                + " " + h.documentId() + " | " + q);
        }
    }
}
