package com.interviewcoach.worker.rag;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

import java.util.ArrayList;
import java.util.List;

/** 테스트용 임베딩: 글자 2개씩(bigram)을 해시해 세는 결정적 벡터. 외부 호출이 없다. */
class HashEmbeddingModel implements EmbeddingModel {
    static final int DIM = 256;

    static float[] vector(String text) {
        float[] v = new float[DIM];
        String s = text.replaceAll("\\s+", ""); // "\s" 는 자바 문자열에서 공백 한 칸이라 줄바꿈을 못 지운다
        for (int i = 0; i + 1 < s.length(); i++) {
            v[Math.floorMod(s.substring(i, i + 2).hashCode(), DIM)] += 1f;
        }
        return v;
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        List<Embedding> out = new ArrayList<>();
        for (int i = 0; i < request.getInstructions().size(); i++) {
            out.add(new Embedding(vector(request.getInstructions().get(i)), i));
        }
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return vector(document.getText());
    }

    @Override
    public int dimensions() {
        return DIM;
    }
}
