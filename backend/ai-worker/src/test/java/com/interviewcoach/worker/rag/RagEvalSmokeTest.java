package com.interviewcoach.worker.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 평가 질문(rag/eval-questions.tsv)으로 검색 품질을 잰다: Recall@5, 1위 적중, 임계값 판정 정확도.
 * 임베딩만 쓴다(유료, RUN_RAG_SMOKE=true). SimpleVectorStore 점수는 Qdrant 와 같다(rag-01 5차).
 */
@EnabledIfEnvironmentVariable(named = "RUN_RAG_SMOKE", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.embedding=openai",
    "spring.ai.model.chat=${RAG_EVAL_CHAT:none}",
    "spring.ai.openai.chat.options.model=${CHAT_MODEL:none}",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.base-url=${OPENAI_BASE_URL:https://api.openai.com}",
    "spring.ai.openai.embedding.options.model=${EMBEDDING_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class RagEvalSmokeTest {
    static final String NONE = "NONE";

    record Case(String expectedDoc, String question) {
    }

    @Autowired
    EmbeddingModel embedding;

    static List<Case> cases() throws Exception {
        String tsv = new ClassPathResource("rag/eval-questions.tsv").getContentAsString(StandardCharsets.UTF_8);
        List<Case> out = new ArrayList<>();
        for (String line : tsv.split("\\R")) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] c = line.split("\t", 2);
            out.add(new Case(c[0].strip(), c[1].strip()));
        }
        return out;
    }

    @Test
    void retrievalQuality() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        for (String name : RagTest.SEED) {
            indexer.index(RagTest.seed(name));
        }
        double threshold = KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL;
        KnowledgeRetriever top5 = new KnowledgeRetriever(store, 5, 0.0);
        int on = 0, recall5 = 0, top1 = 0, grounded = 0, off = 0, noEvidence = 0, within3 = 0, within5 = 0;
        for (Case c : cases()) {
            List<KnowledgeRetriever.Hit> hits = top5.search(c.question()).hits();
            KnowledgeRetriever.Hit best = hits.get(0);
            boolean pass = best.score() >= threshold;
            List<String> docs = hits.stream().map(KnowledgeRetriever.Hit::documentId).toList();
            if (NONE.equals(c.expectedDoc())) {
                off++;
                noEvidence += pass ? 0 : 1;
            } else {
                on++;
                recall5 += docs.contains(c.expectedDoc()) ? 1 : 0;
                top1 += best.documentId().equals(c.expectedDoc()) ? 1 : 0;
                grounded += pass ? 1 : 0;
            }
            // topK 3 과 5 에서 임계값을 넘는 기대 문서 청크가 들어오는지(답변 서비스가 실제로 받는 자료)
            int rank = -1;
            for (int i = 0; i < hits.size(); i++) {
                if (hits.get(i).documentId().equals(c.expectedDoc()) && hits.get(i).score() >= threshold) {
                    rank = i + 1;
                    break;
                }
            }
            if (!NONE.equals(c.expectedDoc())) {
                within3 += rank >= 1 && rank <= 3 ? 1 : 0;
                within5 += rank >= 1 ? 1 : 0;
            }
            System.out.println("RAG_EVAL " + String.format("%.4f", best.score()) + " " + (pass ? "PASS" : "----")
                + " rank=" + rank
                + " expected=" + c.expectedDoc() + " top1=" + best.documentId() + " > " + best.heading()
                + " | " + c.question());
        }
        System.out.println("RAG_EVAL on=" + on + " recall@5=" + recall5 + " top1=" + top1 + " grounded@" + threshold
            + "=" + grounded + " | none=" + off + " no_evidence=" + noEvidence
            + " | expected_doc_above_threshold top3=" + within3 + " top5=" + within5);
        assertThat(on + off).isGreaterThanOrEqualTo(30);
    }

    /**
     * 같은 질문으로 답변 서비스 전체(검색 + LLM 적합성 판단 + 인용 검증)를 잰다. 채팅 호출이 질문 수만큼 들어서
     * RUN_RAG_ANSWER_EVAL=true 와 CHAT_MODEL 이 있을 때만 돈다.
     */
    @Test
    @EnabledIfEnvironmentVariable(named = "RUN_RAG_ANSWER_EVAL", matches = "true")
    void answerQuality(@Autowired org.springframework.ai.chat.model.ChatModel chatModel,
                       @org.springframework.beans.factory.annotation.Value("${CHAT_MODEL}") String modelName) throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(embedding).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        for (String name : RagTest.SEED) {
            indexer.index(RagTest.seed(name));
        }
        var service = new KnowledgeAnswerService(
            new KnowledgeRetriever(store, 3, KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL), chatModel, modelName);
        int on = 0, grounded = 0, off = 0, noEvidence = 0, proposed = 0, verified = 0, chatCalls = 0;
        for (Case c : cases()) {
            KnowledgeAnswer a = service.answer(c.question());
            chatCalls += a.reason() == KnowledgeAnswer.NoEvidenceReason.NO_RETRIEVAL ? 0 : 1;
            boolean isGrounded = a.mode() == KnowledgeRetriever.Mode.GROUNDED;
            if (NONE.equals(c.expectedDoc())) {
                off++;
                noEvidence += isGrounded ? 0 : 1;
            } else {
                on++;
                grounded += isGrounded ? 1 : 0;
            }
            if (isGrounded) {
                proposed += a.proposedCitationCount();
                verified += a.citations().size();
            }
            System.out.println("RAG_ANSWER_EVAL " + a.mode() + " " + (a.reason() == null ? "" : a.reason()) + " expected="
                + c.expectedDoc() + " cites=" + a.citations().size() + "/" + a.proposedCitationCount() + " | " + c.question());
        }
        System.out.println("RAG_ANSWER_EVAL on=" + on + " grounded=" + grounded + " | none=" + off + " no_evidence="
            + noEvidence + " | citations verified=" + verified + "/" + proposed + " chat_calls=" + chatCalls
            + " prompt=" + KnowledgeAnswerService.PROMPT_VERSION + " model=" + modelName);
    }
}
