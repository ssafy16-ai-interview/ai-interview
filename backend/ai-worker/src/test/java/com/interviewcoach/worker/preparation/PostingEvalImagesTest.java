package com.interviewcoach.worker.preparation;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

/** 실측 폴더의 이미지 목록: 정답(gt.json)이 없는 이미지도 넣는다. */
class PostingEvalImagesTest {
    @Test
    void listsEveryPostingImageWithOrWithoutTruth(@TempDir Path dir) throws Exception {
        for (String name : new String[] {"3.png", "1.png", "a.JPG", "b.webp", "gt.json", "notes.txt"}) {
            Files.writeString(dir.resolve(name), "x");
        }
        assertThat(PostingAnalysisSmokeTest.imageNames(dir)).containsExactly("1.png", "3.png", "a.JPG", "b.webp");
    }
}
