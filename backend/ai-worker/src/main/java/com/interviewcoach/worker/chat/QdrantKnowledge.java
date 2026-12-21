package com.interviewcoach.worker.chat;

import com.interviewcoach.worker.rag.KnowledgeRetriever;
import io.qdrant.client.PointIdFactory;
import io.qdrant.client.QdrantClient;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * 게시된 면접 가이드(knowledge_chunks)를 Qdrant 에 올리고, 질문과 가까운 청크를 게시 판에서만 찾는다.
 * <p>
 * point ID 는 knowledge_chunks.id 그대로라 인용 트리거(tr_chat_citation)가 같은 ID 를 확인한다.
 * 원문·권리 메모·게시 상태의 기준은 MySQL 이고, Qdrant 는 검색용 사본이다.
 */
public class QdrantKnowledge implements ChatAnswerJob.KnowledgeSearch {
    private static final Logger log = LoggerFactory.getLogger(QdrantKnowledge.class);

    private final JdbcTemplate jdbc;
    private final QdrantClient client;
    private final VectorStore store;
    private final String collection;
    private final KnowledgeRetriever retriever;

    public QdrantKnowledge(JdbcTemplate jdbc, QdrantClient client, VectorStore store, String collection, int topK,
                           double threshold) {
        this.jdbc = jdbc;
        this.client = client;
        this.store = store;
        this.collection = collection;
        this.retriever = new KnowledgeRetriever(store, topK, threshold);
    }

    @Override
    public List<ChatAnswerJob.Material> search(String question) {
        return retriever.search(question, published()).hits().stream()
            .map(hit -> new ChatAnswerJob.Material("KNOWLEDGE", hit.chunkId(), hit.title() + " > " + hit.heading(),
                hit.text()))
            .toList();
    }

    /** 게시된 판의 청크 중 Qdrant 에 없는 것만 임베딩해 넣는다. 이미 있는 청크는 임베딩 호출을 하지 않는다. */
    @Scheduled(initialDelay = 0, fixedDelayString = "${worker.chat.knowledge-sync-ms:600000}")
    public void sync() {
        List<Document> chunks = jdbc.query("""
            SELECT k.id, k.content, d.id, v.version_no, d.title, COALESCE(k.section_title, '')
            FROM knowledge_chunks k JOIN knowledge_versions v ON v.id = k.version_id AND v.status = 'READY'
            JOIN knowledge_documents d ON d.active_version_id = v.id AND d.status = 'PUBLISHED'
            ORDER BY d.id, k.ordinal_no
            """, (rs, i) -> Document.builder().id(rs.getString(1)).text(rs.getString(2))
            .metadata(Map.of("document_id", rs.getString(3), "version", rs.getInt(4), "title", rs.getString(5),
                "heading", rs.getString(6)))
            .build());
        if (chunks.isEmpty()) return;
        Set<String> present = present(chunks.stream().map(Document::getId).toList());
        List<Document> missing = chunks.stream().filter(chunk -> !present.contains(chunk.getId())).toList();
        if (missing.isEmpty()) return;
        store.add(missing);
        log.info("면접 가이드 청크 {}개를 Qdrant {} 에 올렸다", missing.size(), collection);
    }

    Map<String, Integer> published() {
        Map<String, Integer> out = new LinkedHashMap<>();
        jdbc.query("""
            SELECT d.id, v.version_no FROM knowledge_documents d
            JOIN knowledge_versions v ON v.id = d.active_version_id AND v.status = 'READY'
            WHERE d.status = 'PUBLISHED'
            """, rs -> {
            out.put(rs.getString(1), rs.getInt(2));
        });
        return out;
    }

    private Set<String> present(List<String> ids) {
        try {
            if (!client.collectionExistsAsync(collection).get()) return Set.of();
            var points = client.retrieveAsync(collection, ids.stream().map(id -> PointIdFactory.id(
                java.util.UUID.fromString(id))).toList(), false, false, null).get();
            Set<String> out = new HashSet<>();
            points.forEach(point -> out.add(point.getId().getUuid()));
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Qdrant 조회가 중단됐다", e);
        } catch (ExecutionException e) {
            throw new IllegalStateException("Qdrant 조회 실패", e);
        }
    }
}
