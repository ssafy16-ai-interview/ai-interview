package com.interviewcoach.worker.rag;

import io.qdrant.client.QdrantClient;
import io.qdrant.client.QdrantGrpcClient;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.vectorstore.qdrant.QdrantVectorStore;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 실제 Qdrant(infra/compose/compose.local.yml, gRPC 6334)에 색인·검색이 되는지 본다.
 * 임베딩은 HashEmbeddingModel 이라 GMS 를 쓰지 않는다. 품질이 아니라 저장소 연결을 확인한다.
 * 실행: docker compose -f infra/compose/compose.local.yml up -d qdrant 후 RUN_QDRANT_SMOKE=true.
 */
@EnabledIfEnvironmentVariable(named = "RUN_QDRANT_SMOKE", matches = "true")
class QdrantStoreSmokeTest {

    private final String collection = "smoke_" + UUID.randomUUID().toString().substring(0, 8);
    private QdrantClient client;
    private QdrantVectorStore store;

    @BeforeEach
    void setUp() throws Exception {
        String host = System.getenv().getOrDefault("QDRANT_HOST", "localhost");
        client = new QdrantClient(QdrantGrpcClient.newBuilder(host, 6334, false).build());
        store = QdrantVectorStore.builder(client, new HashEmbeddingModel())
            .collectionName(collection).initializeSchema(true).build();
        store.afterPropertiesSet(); // 스프링 빈이 아니라서 컬렉션 생성을 직접 부른다
    }

    @AfterEach
    void tearDown() throws Exception {
        client.deleteCollectionAsync(collection).get();
        client.close();
    }

    @Test
    void indexIsIdempotentAndKeepsMetadata() throws Exception {
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        KnowledgeSource src = RagTest.seed("experience-star");
        List<MarkdownChunker.Chunk> chunks = indexer.index(src);
        indexer.index(src); // 같은 문서·버전을 다시 넣으면 같은 point id 라 덮어써야 한다

        long count = client.countAsync(collection).get();
        assertThat(count).isEqualTo(chunks.size());

        KnowledgeRetriever.Retrieval r = new KnowledgeRetriever(store, 3, 0.0).search("내가 한 행동을 어떻게 말하나요");
        assertThat(r.hits()).isNotEmpty();
        KnowledgeRetriever.Hit hit = r.hits().get(0);
        assertThat(chunks.stream().map(MarkdownChunker.Chunk::id)).contains(hit.chunkId());
        assertThat(hit.documentId()).isEqualTo("experience-star");
        System.out.println("QDRANT_SMOKE collection=" + collection + " points=" + count + " top=" + hit.chunkId());
    }

    @Test
    void publishedFilterWorksOnQdrantPayload() {
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        String head = "---\ntitle: 답변 구조\nrights_note: 자체 작성\n---\n";
        indexer.index(KnowledgeSource.parse("a", 1, head + "# 결과\n결과는 숫자로 말한다 옛 판\n"));
        indexer.index(KnowledgeSource.parse("a", 2, head + "# 결과\n결과는 숫자로 말한다 새 판\n"));
        indexer.index(KnowledgeSource.parse("b", 1, head + "# 결과\n결과는 숫자로 말한다 미게시\n"));
        var retriever = new KnowledgeRetriever(store, 10, 0.0);

        assertThat(retriever.search("결과는 숫자로 말한다").hits()).hasSize(3);
        assertThat(retriever.search("결과는 숫자로 말한다", java.util.Map.of("a", 2)).hits()).singleElement()
            .satisfies(h -> assertThat(h.text()).contains("새 판"));
        assertThat(retriever.search("결과는 숫자로 말한다", java.util.Map.of("a", 1, "b", 1)).hits())
            .hasSize(2).noneMatch(h -> h.text().contains("새 판"));
    }
}
