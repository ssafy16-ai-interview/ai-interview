package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class QuestionOverlapTest {
    static Question q(String text, String type) {
        return new Question(text, "", "", "", type);
    }

    @Test
    void countsSameTopicPairsAndRepeats() {
        List<Question> questions = List.of(
            q("이 직무에 지원하게 된 계기를 말씀해 주세요.", "intro"),
            q("가상전자에 지원한 이유는 무엇인가요?", "company"),
            q("팀에서 의견이 달랐던 경험이 있다면 어떻게 풀었나요?", "personality"),
            q("동료와 갈등이 생기면 어떻게 하시나요?", "personality"),
            q("API 응답이 느려지면 무엇부터 확인하시겠어요?", "job"));

        assertThat(QuestionOverlap.duplicatePairs(questions)).isEqualTo(2);
        assertThat(QuestionOverlap.repeatedTopics(questions)).isEqualTo(Map.of("지원동기", 1, "의견충돌", 1));
        assertThat(QuestionOverlap.topic("API 응답이 느려지면 무엇부터 확인하시겠어요?")).isNull();
    }

    @Test
    void humanEvalCsvHidesTheModeAndKeepsAMatchingKey(@TempDir Path dir) throws Exception {
        var rows = List.of(
            new PostingAnalysisSmokeTest.Row("사례", "off", 1, true, q("지원 동기를 말씀해 주세요.", "company"), "-", 0, "", ""),
            new PostingAnalysisSmokeTest.Row("사례", "review", 1, true, q("API, \"설계\" 원칙은?", "job"), "O", 4, "", "문제 없음"),
            new PostingAnalysisSmokeTest.Row("사례", "review", 1, false, q("갈등 경험이 있다고 하는데요?", "personality"),
                "X", 3, "no_presupposition", "경험 전제"));

        PostingAnalysisSmokeTest.writeHumanEval(rows, 7, dir);

        List<String> eval = Files.readAllLines(dir.resolve("question-review-eval.csv"), StandardCharsets.UTF_8);
        List<String> key = Files.readAllLines(dir.resolve("question-review-key.csv"), StandardCharsets.UTF_8);
        assertThat(eval).hasSize(4).noneMatch(line -> line.contains("review") || line.contains("off"));
        assertThat(eval.get(0)).isEqualTo("\uFEFFid,질문,유형,실제로_나올_법함(O/X),메모");
        assertThat(String.join("\n", eval)).contains("\"API, \"\"설계\"\" 원칙은?\"");
        assertThat(key).hasSize(4).anyMatch(line -> line.contains(",review,1,N,X,3,\"no_presupposition\""));
        for (int i = 1; i < eval.size(); i++) assertThat(key.get(i)).startsWith(eval.get(i).substring(0, 5));
    }
}
