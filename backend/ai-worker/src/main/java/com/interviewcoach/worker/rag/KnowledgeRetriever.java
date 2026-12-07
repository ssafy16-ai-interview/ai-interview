package com.interviewcoach.worker.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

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

    /**
     * text-embedding-3-small 기준 NO_EVIDENCE 임계값(코사인 유사도) [임시].
     * 2026-12-05 씨앗 지식 6개: 관련 질문 10개의 1위 점수 최소 0.340, 무관 질문 6개 최대 0.242 → 가운데쯤 0.29.
     * 12-06 Qdrant 경로에서도 같은 점수가 나왔다(QdrantThresholdSmokeTest). 면접 주변 질문은 이 값으로 못 거르므로
     * KnowledgeAnswerService 가 LLM 으로 "자료가 질문에 답하는가"를 한 번 더 본다(rag-01-knowledge.md 4·5차).
     * 임베딩 모델을 바꾸면 점수 분포가 달라지므로 다시 재야 한다.
     */
    public static final double THRESHOLD_TEXT_EMBEDDING_3_SMALL = 0.29;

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
        return run(SearchRequest.builder().query(query).topK(topK).similarityThreshold(threshold).build());
    }

    /**
     * 게시된 판만 검색한다. {@code published} = 문서 id → 게시 판(노션 08 「게시 버전 whitelist」, api 가 넘긴다).
     * 색인은 게시와 따로라 새 판을 색인해도 옛 판 point 가 남는다. 거르지 않으면 두 판이 섞여 나온다(rag-01 7절).
     * 게시된 문서가 하나도 없으면 아무것도 찾지 않는다(전체 검색으로 넘어가지 않는다).
     */
    public Retrieval search(String query, Map<String, Integer> published) {
        if (query == null || query.isBlank() || published == null || published.isEmpty()) {
            return new Retrieval(Mode.NO_EVIDENCE, List.of(), topK, threshold);
        }
        return run(SearchRequest.builder().query(query).topK(topK).similarityThreshold(threshold)
            .filterExpression(publishedFilter(published)).build());
    }

    static Filter.Expression publishedFilter(Map<String, Integer> published) {
        var b = new FilterExpressionBuilder();
        FilterExpressionBuilder.Op any = null;
        for (var e : new java.util.TreeMap<>(published).entrySet()) { // 순서를 고정해 같은 입력이면 같은 식
            var one = b.and(b.eq("document_id", e.getKey()), b.eq("version", e.getValue()));
            any = any == null ? one : b.or(any, one);
        }
        return any.build();
    }

    private Retrieval run(SearchRequest request) {
        List<Document> docs = store.similaritySearch(request);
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
