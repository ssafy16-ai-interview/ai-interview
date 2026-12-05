package com.interviewcoach.worker.rag;

import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.core.io.ClassPathResource;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class KnowledgeIndexJobTest {

    static String raw(String name) throws Exception {
        return new ClassPathResource("knowledge/seed/" + name + ".md").getContentAsString(StandardCharsets.UTF_8);
    }

    static KnowledgeIndexJob job(VectorStore store) {
        return new KnowledgeIndexJob(new KnowledgeIndexer(store, new MarkdownChunker(600)), new MarkdownChunker(600),
            "text-embedding-3-small", 1536);
    }

    @Test
    void readyRowsMatchVectorPointsAndSchemaLimits() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        String md = raw("experience-star");
        var r = job(store).run(KnowledgeSource.parse("experience-star", 1, md), md, null);

        assertThat(r.version().status()).isEqualTo(KnowledgeIndexJob.Status.READY);
        assertThat(r.version().chunkCount()).isEqualTo(r.chunks().size()).isEqualTo(r.version().indexedCount());
        assertThat(r.version().collectionName()).isEqualTo("knowledge_text_embedding_3_small_1536");
        assertThat(r.version().documentUuid()).hasSize(36).isEqualTo(KnowledgeIndexJob.documentUuid("experience-star"));
        assertThat(r.version().checksum()).hasSize(64);
        assertThat(r.chunks()).allSatisfy(c -> {
            assertThat(c.id()).hasSize(36);
            assertThat(c.checksum()).hasSize(64);
            assertThat(c.tokenCount()).isPositive();
            assertThat(c.sectionTitle()).hasSizeLessThanOrEqualTo(255);
        });
        // knowledge_chunks.id 와 Qdrant point id 가 같아야 인용 검증이 원문을 찾는다
        List<String> found = store.similaritySearch(SearchRequest.builder().query("행동").topK(50).build())
            .stream().map(Document::getId).toList();
        assertThat(found).containsExactlyInAnyOrderElementsOf(r.chunks().stream().map(KnowledgeIndexJob.ChunkRow::id).toList());
    }

    @Test
    void sameChecksumIsSkippedWithoutTouchingStore() throws Exception {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        String md = raw("speaking");
        var src = KnowledgeSource.parse("speaking", 1, md);
        var first = job(store).run(src, md, null);
        var second = job(store).run(src, md, first.version().checksum());
        assertThat(second.version().status()).isEqualTo(KnowledgeIndexJob.Status.SKIPPED);
        assertThat(second.version().indexedCount()).isZero();
        assertThat(second.chunks()).isEmpty();
    }

    @Test
    void storeFailureIsReportedNotHidden() throws Exception {
        VectorStore broken = new VectorStore() {
            @Override
            public void add(List<Document> documents) {
                throw new IllegalStateException("qdrant down");
            }

            @Override
            public void delete(List<String> idList) {
            }

            @Override
            public void delete(Filter.Expression filterExpression) {
            }

            @Override
            public List<Document> similaritySearch(SearchRequest request) {
                return List.of();
            }
        };
        String md = raw("nonverbal");
        var r = job(broken).run(KnowledgeSource.parse("nonverbal", 1, md), md, null);
        assertThat(r.version().status()).isEqualTo(KnowledgeIndexJob.Status.FAILED);
        assertThat(r.version().errorCode()).isEqualTo("VECTOR_STORE_ERROR");
        assertThat(r.version().indexedCount()).isZero();
    }
}
