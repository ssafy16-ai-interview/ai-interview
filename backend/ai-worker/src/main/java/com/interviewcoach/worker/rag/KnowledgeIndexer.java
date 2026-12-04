package com.interviewcoach.worker.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;

/**
 * 청크를 벡터 저장소(Qdrant)에 넣는다. 공용 인덱스에는 검수된 지식만 넣는다(POL-48·50):
 * 개인 영상·전사·보고서·채팅은 이 경로로 오지 않는다.
 */
public class KnowledgeIndexer {

    private final VectorStore store;
    private final MarkdownChunker chunker;

    public KnowledgeIndexer(VectorStore store, MarkdownChunker chunker) {
        this.store = store;
        this.chunker = chunker;
    }

    /** 반환: 색인한 청크(knowledge_chunks 에 같은 id·내용으로 저장할 것). */
    public List<MarkdownChunker.Chunk> index(KnowledgeSource src) {
        List<MarkdownChunker.Chunk> chunks = chunker.split(src);
        List<Document> docs = chunks.stream()
            .map(c -> new Document(c.id(), c.heading() + "\n" + c.content(), Map.of(
                "document_id", c.documentId(), "version", c.version(), "ordinal", c.ordinal(),
                "title", src.title(), "heading", c.heading())))
            .toList();
        if (!docs.isEmpty()) {
            store.add(docs);
        }
        return chunks;
    }
}
