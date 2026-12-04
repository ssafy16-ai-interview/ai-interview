package com.interviewcoach.worker.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 질문으로 지식을 찾고, 답변에 붙일 인용을 검증한다.
 * 인용은 이번에 실제로 검색된 청크이고, 발췌문이 그 청크 원문에 그대로 있을 때만 남긴다(모델이 만든 URL·인용 금지).
 */
public class KnowledgeRetriever {

    public enum Mode { GROUNDED, NO_EVIDENCE }

    public record Hit(String chunkId, String documentId, String title, String heading, String text, double score) {
    }

    public record Retrieval(Mode mode, List<Hit> hits, int topK, double threshold) {
    }

    public record Citation(String chunkId, String excerpt) {
    }

    private final VectorStore store;
    private final int topK;
    private final double threshold;

    public KnowledgeRetriever(VectorStore store, int topK, double threshold) {
        this.store = store;
        this.topK = topK;
        this.threshold = threshold;
    }

    public Retrieval search(String query) {
        if (query == null || query.isBlank()) {
            return new Retrieval(Mode.NO_EVIDENCE, List.of(), topK, threshold);
        }
        List<Document> docs = store.similaritySearch(
            SearchRequest.builder().query(query).topK(topK).similarityThreshold(threshold).build());
        List<Hit> hits = docs == null ? List.of() : docs.stream().map(KnowledgeRetriever::toHit).toList();
        return new Retrieval(hits.isEmpty() ? Mode.NO_EVIDENCE : Mode.GROUNDED, hits, topK, threshold);
    }

    /** 모델이 낸 인용 중 실제 검색 결과에 있고 발췌가 원문과 일치하는 것만 남긴다. */
    public static List<Citation> verify(Retrieval retrieval, List<Citation> proposed) {
        Map<String, Hit> byId = retrieval.hits().stream()
            .collect(Collectors.toMap(Hit::chunkId, Function.identity(), (a, b) -> a));
        return proposed == null ? List.of() : proposed.stream()
            .filter(c -> c != null && c.chunkId() != null && c.excerpt() != null && !c.excerpt().isBlank())
            .filter(c -> byId.containsKey(c.chunkId()) && normalize(byId.get(c.chunkId()).text())
                .contains(normalize(c.excerpt())))
            .distinct()
            .toList();
    }

    private static String normalize(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }

    private static Hit toHit(Document d) {
        Map<String, Object> m = d.getMetadata();
        return new Hit(d.getId(), String.valueOf(m.get("document_id")), String.valueOf(m.get("title")),
            String.valueOf(m.get("heading")), d.getText(), d.getScore() == null ? 0.0 : d.getScore());
    }
}
