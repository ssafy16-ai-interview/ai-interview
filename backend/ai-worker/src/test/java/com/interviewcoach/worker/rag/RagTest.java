package com.interviewcoach.worker.rag;

import org.junit.jupiter.api.Test;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RagTest {

    static final List<String> SEED = List.of("experience-star", "answer-structure", "followup-questions",
        "speaking", "nonverbal", "motivation");

    static KnowledgeSource seed(String name) throws IOException {
        String md = new ClassPathResource("knowledge/seed/" + name + ".md").getContentAsString(StandardCharsets.UTF_8);
        return KnowledgeSource.parse(name, 1, md);
    }

    @Test
    void parseReadsFrontMatterAndRequiresRightsNote() throws IOException {
        KnowledgeSource s = seed("experience-star");
        assertThat(s.title()).isEqualTo("경험 질문 답변 구조 (STAR)");
        assertThat(s.headings()).contains("STAR 구조");
        assertThatThrownBy(() -> KnowledgeSource.parse("x", 1, "---\ntitle: t\n---\n본문"))
            .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void everySeedDocumentHasRightsNote() throws IOException {
        for (String name : SEED) {
            assertThat(seed(name).rightsNote()).isNotBlank();
        }
    }

    @Test
    void chunkerSplitsByHeadingWithStableIdsAndSizeLimit() {
        String body = "# 가\n" + "가나다라 ".repeat(60) + "\n\n" + "마바사 ".repeat(60) + "\n# 나\n짧은 절\n";
        KnowledgeSource src = new KnowledgeSource("doc", 2, "제목", "자체 작성", body);
        List<MarkdownChunker.Chunk> a = new MarkdownChunker(300).split(src);
        List<MarkdownChunker.Chunk> b = new MarkdownChunker(300).split(src);
        assertThat(a).extracting(MarkdownChunker.Chunk::id).isEqualTo(b.stream().map(MarkdownChunker.Chunk::id).toList());
        assertThat(a).allMatch(c -> c.content().length() <= 300);
        assertThat(a).extracting(MarkdownChunker.Chunk::heading).contains("가", "나");
        assertThat(a.get(a.size() - 1).content()).isEqualTo("짧은 절");
    }

    @Test
    void retrieveFindsRelevantChunkAndVerifiesCitations() throws IOException {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        for (String name : SEED) {
            indexer.index(seed(name));
        }
        KnowledgeRetriever retriever = new KnowledgeRetriever(store, 3, 0.0);
        KnowledgeRetriever.Retrieval r = retriever.search("군말 음 어를 줄이는 방법");
        assertThat(r.mode()).isEqualTo(KnowledgeRetriever.Mode.GROUNDED);
        // 가짜 임베딩이라 순위 품질이 아니라 경로를 본다(실제 품질은 KnowledgeSmokeTest)
        KnowledgeRetriever.Hit speaking = r.hits().stream().filter(h -> h.documentId().equals("speaking"))
            .findFirst().orElseThrow();

        String real = speaking.chunkId();
        List<KnowledgeRetriever.Citation> ok = KnowledgeRetriever.verify(r, List.of(
            new KnowledgeRetriever.Citation(real, "짧게 멈추고"),                    // 원문에 있음
            new KnowledgeRetriever.Citation(real, "군말은 하루 10번이 적당하다"),     // 원문에 없음
            new KnowledgeRetriever.Citation("not-retrieved", "짧게 멈추고")));         // 검색 안 된 청크
        assertThat(ok).extracting(KnowledgeRetriever.Citation::excerpt).containsExactly("짧게 멈추고");
    }

    @Test
    void blankQueryHasNoEvidence() {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        assertThat(new KnowledgeRetriever(store, 3, 0.0).search(" ").mode())
            .isEqualTo(KnowledgeRetriever.Mode.NO_EVIDENCE);
    }
}
