package com.interviewcoach.worker.rag;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 지식 문서 한 판을 색인하고 knowledge_versions·knowledge_chunks 에 쓸 값을 만든다(V2 G2·G3).
 * DB 저장과 knowledge_index_jobs lease 는 호출하는 쪽 몫이고, 여기서는 순서와 결과만 정한다.
 * <ul>
 *   <li>원문 checksum 이 이전 판과 같으면 다시 색인하지 않는다(SKIPPED).</li>
 *   <li>저장소(Qdrant) 오류는 숨기지 않고 FAILED 와 오류 코드로 돌려준다. 색인 일부만 된 상태를 READY 로 두지 않는다.</li>
 * </ul>
 */
public class KnowledgeIndexJob {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeIndexJob.class);

    public static final String CHUNKER_VERSION = "markdown-heading-v1";

    public enum Status { READY, FAILED, SKIPPED }

    public record VersionRow(String documentUuid, String documentSlug, int versionNo, String checksum, Status status,
                             String embeddingModel, int embeddingDimensions, String chunkerVersion,
                             String collectionName, int chunkCount, int indexedCount, String errorCode) {
    }

    public record ChunkRow(String id, int ordinalNo, String content, int tokenCount, String sectionTitle,
                           String checksum, Map<String, Object> metadata) {
    }

    public record Result(VersionRow version, List<ChunkRow> chunks) {
    }

    private final KnowledgeIndexer indexer;
    private final MarkdownChunker chunker;
    private final String embeddingModel;
    private final int dimensions;

    public KnowledgeIndexJob(KnowledgeIndexer indexer, MarkdownChunker chunker, String embeddingModel,
                             int dimensions) {
        this.indexer = indexer;
        this.chunker = chunker;
        this.embeddingModel = embeddingModel;
        this.dimensions = dimensions;
    }

    /** 임베딩 모델·차원이 다르면 벡터를 섞을 수 없으므로 컬렉션을 나눈다. */
    public static String collectionName(String model, int dims) {
        return "knowledge_" + model.replaceAll("[^A-Za-z0-9]+", "_") + "_" + dims;
    }

    /** knowledge_documents.id(CHAR 36). 문서 slug 로 정해지는 UUID 라 다시 돌려도 같다. */
    public static String documentUuid(String slug) {
        return UUID.nameUUIDFromBytes(("knowledge-doc:" + slug).getBytes(StandardCharsets.UTF_8)).toString();
    }

    public Result run(KnowledgeSource src, String rawMarkdown, String previousChecksum) {
        String checksum = sha256(rawMarkdown);
        String collection = collectionName(embeddingModel, dimensions);
        List<MarkdownChunker.Chunk> chunks = chunker.split(src);
        List<ChunkRow> rows = chunks.stream().map(c -> new ChunkRow(c.id(), c.ordinal(), c.content(),
            estimateTokens(c.content()), c.heading(), sha256(c.content()),
            Map.<String, Object>of("document_slug", src.documentId(), "language", "ko"))).toList();
        if (checksum.equals(previousChecksum)) {
            return new Result(version(src, checksum, Status.SKIPPED, collection, rows.size(), 0, null), List.of());
        }
        try {
            indexer.index(src);
        } catch (RuntimeException e) {
            log.warn("지식 색인 실패: doc={} version={} collection={}", src.documentId(), src.version(), collection, e);
            return new Result(version(src, checksum, Status.FAILED, collection, rows.size(), 0,
                "VECTOR_STORE_ERROR"), rows);
        }
        return new Result(version(src, checksum, Status.READY, collection, rows.size(), rows.size(), null), rows);
    }

    private VersionRow version(KnowledgeSource src, String checksum, Status status, String collection, int chunkCount,
                               int indexed, String error) {
        return new VersionRow(documentUuid(src.documentId()), src.documentId(), src.version(), checksum, status,
            embeddingModel, dimensions, CHUNKER_VERSION, collection, chunkCount, indexed, error);
    }

    /**
     * token_count 는 NOT NULL 인데 토크나이저 의존성이 없다. 한국어는 대략 글자 1.5개당 토큰 1개로 어림한다 [임시].
     * 비용 추정·청크 크기 점검용이고 과금 계산에는 쓰지 않는다.
     */
    static int estimateTokens(String text) {
        int chars = text.strip().length();
        return chars == 0 ? 0 : Math.max(1, (int) Math.ceil(chars / 1.5));
    }

    static String sha256(String text) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 을 쓸 수 없다", e);
        }
    }
}
