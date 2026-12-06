package com.interviewcoach.worker.rag;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 운영 저장소 Qdrant 경로로 NO_EVIDENCE 임계값을 확인하고, 임계값을 정할 때 쓴 SimpleVectorStore 와 점수가 같은지 본다.
 * 실제 임베딩(유료) + 로컬 Qdrant 가 필요해서 RUN_RAG_SMOKE=true 와 RUN_QDRANT_SMOKE=true 가 모두 있어야 돈다.
 * 같은 문장은 한 번만 임베딩한다(두 저장소가 캐시를 같이 쓴다).
 */
@EnabledIfEnvironmentVariable(named = "RUN_RAG_SMOKE", matches = "true")
@EnabledIfEnvironmentVariable(named = "RUN_QDRANT_SMOKE", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.embedding=openai",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.base-url=${OPENAI_BASE_URL:https://api.openai.com}",
    "spring.ai.openai.embedding.options.model=${EMBEDDING_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class QdrantThresholdSmokeTest {
    @Autowired
    EmbeddingModel embedding;

    @Test
    void qdrantScoresMatchSimpleStore() throws Exception {
        CachingEmbedding cached = new CachingEmbedding(embedding);
        String collection = "threshold_" + UUID.randomUUID().toString().substring(0, 8);
        String host = System.getenv().getOrDefault("QDRANT_HOST", "localhost");
        QdrantClient client = new QdrantClient(QdrantGrpcClient.newBuilder(host, 6334, false).build());
        try {
            QdrantVectorStore qdrant = QdrantVectorStore.builder(client, cached)
                .collectionName(collection).initializeSchema(true).build();
            qdrant.afterPropertiesSet();
            SimpleVectorStore simple = SimpleVectorStore.builder(cached).build();
            for (VectorStore s : List.of(simple, qdrant)) {
                KnowledgeIndexer indexer = new KnowledgeIndexer(s, new MarkdownChunker(600));
                for (String name : RagTest.SEED) {
                    indexer.index(RagTest.seed(name));
                }
            }
            double threshold = KnowledgeRetriever.THRESHOLD_TEXT_EMBEDDING_3_SMALL;
            var simpleRetriever = new KnowledgeRetriever(simple, 1, 0.0);
            var qdrantRetriever = new KnowledgeRetriever(qdrant, 1, 0.0);
            var qdrantGated = new KnowledgeRetriever(qdrant, 3, threshold);
            double minOn = 1;
            double maxOff = 0;
            int wrong = 0;
            maxDiff = 0;
            for (String q : KnowledgeSmokeTest.QUERIES.keySet()) {
                minOn = Math.min(minOn, line("on  ", q, simpleRetriever, qdrantRetriever, qdrantGated));
                wrong += qdrantGated.search(q).mode() == KnowledgeRetriever.Mode.GROUNDED ? 0 : 1;
            }
            for (String q : KnowledgeSmokeTest.OFF_TOPIC) {
                maxOff = Math.max(maxOff, line("off ", q, simpleRetriever, qdrantRetriever, qdrantGated));
                wrong += qdrantGated.search(q).mode() == KnowledgeRetriever.Mode.NO_EVIDENCE ? 0 : 1;
            }
            for (String q : KnowledgeSmokeTest.NEAR_TOPIC) {
                line("near", q, simpleRetriever, qdrantRetriever, qdrantGated);
            }
            System.out.println("QDRANT_THRESHOLD qdrant min_on=" + String.format("%.4f", minOn) + " max_off="
                + String.format("%.4f", maxOff) + " threshold=" + threshold + " wrong=" + wrong
                + " embedding_calls=" + cached.calls);
            System.out.println("QDRANT_THRESHOLD simple_vs_qdrant max_diff=" + String.format("%.6f", maxDiff));
            assertThat(wrong).isZero();
            assertThat(maxDiff).isLessThan(1e-3);
        } finally {
            // 컬렉션을 만들기 전에 실패하면 지울 것이 없다. 원래 예외를 가리지 않게 있을 때만 지운다
            if (client.collectionExistsAsync(collection).get()) {
                client.deleteCollectionAsync(collection).get();
            }
            client.close();
        }
    }

    /** 한 질문의 두 저장소 1위 점수와 Qdrant 임계값 판정을 찍고, Qdrant 1위 점수를 돌려준다. */
    private static double line(String kind, String q, KnowledgeRetriever simple, KnowledgeRetriever qdrant,
                               KnowledgeRetriever gated) {
        KnowledgeRetriever.Hit a = simple.search(q).hits().get(0);
        KnowledgeRetriever.Hit b = qdrant.search(q).hits().get(0);
        System.out.println("QDRANT_THRESHOLD " + kind + " simple=" + String.format("%.4f", a.score())
            + " qdrant=" + String.format("%.4f", b.score()) + " " + gated.search(q).mode() + " " + b.documentId()
            + " | " + q);
        maxDiff = Math.max(maxDiff, Math.abs(a.score() - b.score()));
        return b.score();
    }

    private static double maxDiff;

    /** 같은 글은 한 번만 실제 모델로 보낸다. */
    static class CachingEmbedding implements EmbeddingModel {
        private final EmbeddingModel delegate;
        private final Map<String, float[]> cache = new HashMap<>();
        int calls;

        CachingEmbedding(EmbeddingModel delegate) {
            this.delegate = delegate;
        }

        @Override
        public EmbeddingResponse call(EmbeddingRequest request) {
            List<String> texts = request.getInstructions();
            List<String> missing = texts.stream().filter(t -> !cache.containsKey(t)).distinct().toList();
            if (!missing.isEmpty()) {
                calls++;
                List<Embedding> got = delegate.call(new EmbeddingRequest(missing, request.getOptions())).getResults();
                for (int i = 0; i < missing.size(); i++) {
                    cache.put(missing.get(i), got.get(i).getOutput());
                }
            }
            List<Embedding> out = new ArrayList<>();
            for (int i = 0; i < texts.size(); i++) {
                out.add(new Embedding(cache.get(texts.get(i)), i));
            }
            return new EmbeddingResponse(out);
        }

        /**
         * 무엇을 임베딩할지는 실제 모델에 맡긴다. OpenAiEmbeddingModel 은 이 메서드를 덮어써서 메타데이터(제목·소제목 등)를
         * 붙인 글을 쓴다. 감싸면서 이걸 빠뜨리면 배치 경로(Qdrant)만 본문을 임베딩해 점수가 최대 0.125 달라진다(2026-12-06).
         */
        @Override
        public String getEmbeddingContent(Document document) {
            return delegate.getEmbeddingContent(document);
        }

        @Override
        public float[] embed(Document document) {
            return call(new EmbeddingRequest(List.of(getEmbeddingContent(document)), null)).getResults().get(0).getOutput();
        }

        @Override
        public int dimensions() {
            return delegate.dimensions();
        }
    }
}
