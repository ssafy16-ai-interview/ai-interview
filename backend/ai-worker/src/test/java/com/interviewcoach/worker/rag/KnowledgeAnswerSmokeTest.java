package com.interviewcoach.worker.rag;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영과 같은 경로(Qdrant + 임계값 0.29 + LLM 자료 적합성 판단)로 지식 질문에 답해 본다.
 * 유료 호출(임베딩 + 채팅)과 로컬 Qdrant 가 필요하다: RUN_RAG_SMOKE=true, RUN_QDRANT_SMOKE=true, CHAT_MODEL.
 */
@EnabledIfEnvironmentVariable(named = "RUN_RAG_SMOKE", matches = "true")
@EnabledIfEnvironmentVariable(named = "RUN_QDRANT_SMOKE", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.embedding=openai",
    "spring.ai.model.chat=openai",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.base-url=${OPENAI_BASE_URL:https://api.openai.com}",
    "spring.ai.openai.embedding.options.model=${EMBEDDING_MODEL}",
    "spring.ai.openai.chat.options.model=${CHAT_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class KnowledgeAnswerSmokeTest {
    @Autowired
    EmbeddingModel embedding;
    @Autowired
    ChatModel chatModel;
    @Value("${CHAT_MODEL}")
    String modelName;

    /** 질문 → 기대 결과. 근거 있음 3개, 면접 주변 질문 4개(임계값 근처·위, 자료가 답하지 않음), 1위 문서가 어긋나는 1개("?" 는 판정 안 함). */
    static final Map<String, String> CASES = new LinkedHashMap<>();

    static {
        CASES.put("STAR 기법이 뭔가요?", "GROUNDED");
        CASES.put("말할 때 음 어 소리를 너무 많이 내요", "GROUNDED");
        CASES.put("이 회사에 왜 지원했는지 어떻게 답하죠?", "GROUNDED");
        CASES.put("면접 전날 긴장돼서 잠이 안 와요", "NO_EVIDENCE");
        CASES.put("이력서에 프로젝트를 어떻게 적나요?", "NO_EVIDENCE");
        CASES.put("자기소개서 첨삭해 주세요", "NO_EVIDENCE");
        CASES.put("연봉 협상은 어떻게 해야 하나요?", "NO_EVIDENCE");
        CASES.put("결과에 숫자가 없으면 어떻게 하죠?", "?");
        // 프롬프트 v2 예시에 없는 질문(과적합 확인용, 12-06 추가)
        CASES.put("면접관 눈을 계속 봐야 하나요?", "GROUNDED");
        CASES.put("모르는 걸 물어보면 어떻게 대답하죠?", "GROUNDED");
        CASES.put("포트폴리오는 어떻게 준비하나요?", "NO_EVIDENCE");
        CASES.put("코딩 테스트는 어떻게 공부하나요?", "NO_EVIDENCE");
        CASES.put("면접 끝나고 감사 메일을 보내야 하나요?", "NO_EVIDENCE");
        CASES.put("면접 대기실에서는 뭘 하고 있어야 하나요?", "NO_EVIDENCE");
    }

    @Test
    void answersThroughQdrantWithMaterialCheck() throws Exception {
        String collection = "answer_" + UUID.randomUUID().toString().substring(0, 8);
        String host = System.getenv().getOrDefault("QDRANT_HOST", "localhost");
        QdrantClient client = new QdrantClient(QdrantGrpcClient.newBuilder(host, 6334, false).build());
        try {
            QdrantVectorStore store = QdrantVectorStore.builder(client, embedding)
                .collectionName(collection).initializeSchema(true).build();
            store.afterPropertiesSet();
            KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
            for (String name : RagTest.SEED) {
                indexer.index(RagTest.seed(name));
            }
            var service = new KnowledgeAnswerService(
                new KnowledgeRetriever(store, 3, KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL), chatModel, modelName);
            var probe = new KnowledgeRetriever(store, 1, 0.0); // 임계값 없이 1위 점수만 본다
            int wrong = 0;
            for (var e : CASES.entrySet()) {
                KnowledgeRetriever.Hit top = probe.search(e.getKey()).hits().get(0);
                System.out.println("RAG_ANSWER top=" + String.format("%.4f", top.score()) + " " + top.documentId());
                long t0 = System.nanoTime();
                KnowledgeAnswer a = service.answer(e.getKey());
                long ms = (System.nanoTime() - t0) / 1_000_000;
                if (!e.getValue().equals("?") && !e.getValue().equals(a.mode().name())) {
                    wrong++;
                }
                System.out.println("RAG_ANSWER " + a.mode() + " reason=" + a.reason() + " expected=" + e.getValue()
                    + " ms=" + ms + " retrieved=" + a.retrievedIds().size() + " citations=" + a.citations().size()
                    + " | " + e.getKey());
                System.out.println("RAG_ANSWER   answer=" + a.content().replace('\n', ' '));
                a.citations().forEach(c -> System.out.println("RAG_ANSWER   cite " + c.excerpt()));
            }
            System.out.println("RAG_ANSWER wrong=" + wrong + " model=" + modelName);
            assertThat(wrong).isZero();
        } finally {
            if (client.collectionExistsAsync(collection).get()) {
                client.deleteCollectionAsync(collection).get();
            }
            client.close();
        }
    }
}
