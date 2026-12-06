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

    // ---- 코드 리뷰 12-06 회귀 ----

    private static KnowledgeSource src(int version, String body) {
        return new KnowledgeSource("d", version, "문서", "자체 작성", body);
    }

    @Test
    void reindexingSameVersionRemovesChunksThatDisappeared() {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        indexer.index(src(1, "# 하나\n첫 내용\n# 둘\n둘 내용\n# 셋\n셋 오래된 내용\n"));
        indexer.index(src(1, "# 하나\n첫 내용\n# 둘\n둘 내용\n"));
        var all = store.similaritySearch(org.springframework.ai.vectorstore.SearchRequest.builder()
            .query("셋 오래된 내용").topK(10).similarityThresholdAll().build());
        assertThat(all).hasSize(2).noneMatch(d -> d.getText().contains("셋 오래된"));
    }

    @Test
    void onlyRealHeadingsSplitAndCodeBlocksStayWhole() {
        var chunks = new MarkdownChunker(600).split(src(1,
            "# 준비\n```bash\n# 녹음 켜기\nrecord --on\n```\n#1 핵심은 결론부터다.\n"));
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0).heading()).isEqualTo("준비");
        assertThat(chunks.get(0).content()).contains("# 녹음 켜기\nrecord --on").contains("#1 핵심은 결론부터다.");
    }

    @Test
    void longParagraphIsNotCutInsideSurrogatePair() {
        String para = "가".repeat(99) + "😀" + "나".repeat(50);
        var chunks = new MarkdownChunker(100).split(src(1, para));
        assertThat(String.join("", chunks.stream().map(MarkdownChunker.Chunk::content).toList())).isEqualTo(para);
        assertThat(chunks).allSatisfy(c ->
            assertThat(Character.isHighSurrogate(c.content().charAt(c.content().length() - 1))).isFalse());
    }

    @Test
    void frontMatterIsReadWithUtf8Bom() {
        var s = KnowledgeSource.parse("d", 1, "﻿---\ntitle: 제목\nrights_note: 자체 작성\n---\n본문\n");
        assertThat(s.title()).isEqualTo("제목");
    }

    @Test
    void searchWithPublishedVersionsSkipsOldAndUnpublished() {
        SimpleVectorStore store = SimpleVectorStore.builder(new HashEmbeddingModel()).build();
        KnowledgeIndexer indexer = new KnowledgeIndexer(store, new MarkdownChunker(600));
        String head = "---\ntitle: 답변 구조\nrights_note: 자체 작성\n---\n";
        indexer.index(KnowledgeSource.parse("a", 1, head + "# 결과\n결과는 숫자로 말한다 옛 판\n"));
        indexer.index(KnowledgeSource.parse("a", 2, head + "# 결과\n결과는 숫자로 말한다 새 판\n"));
        indexer.index(KnowledgeSource.parse("b", 1, head + "# 결과\n결과는 숫자로 말한다 미게시\n"));
        var retriever = new KnowledgeRetriever(store, 10, 0.0);

        var all = retriever.search("결과는 숫자로 말한다");
        assertThat(all.hits()).hasSize(3); // 거르지 않으면 옛 판·미게시가 섞인다

        var published = retriever.search("결과는 숫자로 말한다", java.util.Map.of("a", 2));
        assertThat(published.hits()).singleElement()
            .satisfies(h -> assertThat(h.text()).contains("새 판"));

        assertThat(retriever.search("결과는 숫자로 말한다", java.util.Map.of()).mode())
            .isEqualTo(KnowledgeRetriever.Mode.NO_EVIDENCE);
    }

    @Test
    void publishedFilterCoversEveryDocument() {
        String f = KnowledgeRetriever.publishedFilter(java.util.Map.of("b", 1, "a", 2, "c", 3)).toString();
        assertThat(f).contains("a").contains("b").contains("c");
    }
}
