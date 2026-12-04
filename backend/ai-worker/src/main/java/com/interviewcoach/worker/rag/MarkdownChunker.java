package com.interviewcoach.worker.rag;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 마크다운을 제목(#) 단위로 나누고, 긴 절은 문단 경계에서 maxChars 이하로 다시 나눈다.
 * 청크 id 는 (문서, 판, 순번)으로 정해지는 UUID 라 다시 색인해도 같은 id 가 나온다(Qdrant point id = knowledge_chunks.id).
 */
public final class MarkdownChunker {

    public record Chunk(String id, String documentId, int version, int ordinal, String heading, String content) {
    }

    private final int maxChars;

    public MarkdownChunker(int maxChars) {
        if (maxChars < 100) {
            throw new IllegalArgumentException("maxChars 는 100 이상");
        }
        this.maxChars = maxChars;
    }

    public List<Chunk> split(KnowledgeSource src) {
        List<Chunk> out = new ArrayList<>();
        String heading = src.title();
        StringBuilder section = new StringBuilder();
        for (String line : src.body().split("\n")) {
            if (line.startsWith("#")) {
                flush(src, heading, section, out);
                heading = line.replaceFirst("^#+\\s*", "").strip();
            } else {
                section.append(line).append('\n');
            }
        }
        flush(src, heading, section, out);
        return out;
    }

    private void flush(KnowledgeSource src, String heading, StringBuilder section, List<Chunk> out) {
        String text = section.toString().strip();
        section.setLength(0);
        if (text.isEmpty()) {
            return;
        }
        StringBuilder piece = new StringBuilder();
        for (String para : text.split("\n\\s*\n")) {
            String p = para.strip();
            if (piece.length() > 0 && piece.length() + p.length() + 2 > maxChars) {
                add(src, heading, piece.toString(), out);
                piece.setLength(0);
            }
            if (p.length() > maxChars) { // 문단 하나가 너무 길면 글자 수로 자른다
                for (int i = 0; i < p.length(); i += maxChars) {
                    add(src, heading, p.substring(i, Math.min(p.length(), i + maxChars)), out);
                }
                continue;
            }
            if (piece.length() > 0) {
                piece.append("\n\n");
            }
            piece.append(p);
        }
        if (piece.length() > 0) {
            add(src, heading, piece.toString(), out);
        }
    }

    private static void add(KnowledgeSource src, String heading, String content, List<Chunk> out) {
        int ordinal = out.size();
        String key = src.documentId() + "#" + src.version() + "#" + ordinal;
        String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
        out.add(new Chunk(id, src.documentId(), src.version(), ordinal, heading, content));
    }
}
