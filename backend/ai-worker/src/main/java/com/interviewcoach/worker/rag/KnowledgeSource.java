package com.interviewcoach.worker.rag;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 색인할 지식 문서 하나(knowledge_documents + knowledge_versions 한 판).
 * 마크다운 앞머리(--- 로 감싼 key: value)에 title·rights_note 를 둔다. rights_note 가 없으면 색인하지 않는다.
 */
public record KnowledgeSource(String documentId, int version, String title, String rightsNote, String body) {

    public KnowledgeSource {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("documentId 가 비었다");
        }
        if (rightsNote == null || rightsNote.isBlank()) {
            throw new IllegalArgumentException("rights_note 없는 자료는 색인하지 않는다: " + documentId);
        }
    }

    /** "---\ntitle: ..\nrights_note: ..\n---\n본문" 형식을 읽는다. */
    public static KnowledgeSource parse(String documentId, int version, String markdown) {
        String text = markdown.replace("\r\n", "\n");
        if (text.startsWith("﻿")) { // 메모장 등이 붙이는 UTF-8 BOM 때문에 앞머리를 못 읽지 않게
            text = text.substring(1);
        }
        Map<String, String> meta = new LinkedHashMap<>();
        String body = text;
        if (text.startsWith("---\n")) {
            int end = text.indexOf("\n---\n", 4);
            if (end < 0) {
                throw new IllegalArgumentException("앞머리가 닫히지 않았다: " + documentId);
            }
            for (String line : text.substring(4, end).split("\n")) {
                int i = line.indexOf(':');
                if (i > 0) {
                    meta.put(line.substring(0, i).strip(), line.substring(i + 1).strip());
                }
            }
            body = text.substring(end + 5);
        }
        return new KnowledgeSource(documentId, version, meta.getOrDefault("title", documentId),
            meta.get("rights_note"), body);
    }

    /** 헤더 줄 목록을 모은다(테스트·디버그용). */
    List<String> headings() {
        List<String> out = new ArrayList<>();
        for (String line : body.split("\n")) {
            if (MarkdownChunker.isHeading(line)) {
                out.add(MarkdownChunker.headingText(line));
            }
        }
        return out;
    }
}
