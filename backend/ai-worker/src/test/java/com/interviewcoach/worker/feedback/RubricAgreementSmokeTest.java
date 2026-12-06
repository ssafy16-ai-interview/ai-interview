package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.interviewcoach.worker.feedback.RubricAgreement.Cell;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 평가 기준 E-1·E-2: 사람 두 명의 채점과 LLM 반복 채점의 일치도를 잰다.
 * 답변·채점 파일은 개인 발화가 들어갈 수 있어 저장소 밖 RUBRIC_EVAL_DIR 에 둔다.
 * <ul>
 *   <li>answers.tsv: answer_id, question, span_id, start_ms, end_ms, text (발화 한 줄에 한 행, 탭 구분)</li>
 *   <li>ratings.csv: rater, answer_id, rubric_key, verdict (rater 는 정확히 두 명)</li>
 * </ul>
 * LLM 호출 = 답변 수 × FEEDBACK_REPEAT(기본 3). 유료라 RUN_RUBRIC_EVAL=true 일 때만 돈다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_RUBRIC_EVAL", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.chat=openai",
    "spring.ai.openai.api-key=${OPENAI_API_KEY}",
    "spring.ai.openai.base-url=${OPENAI_BASE_URL:https://api.openai.com}",
    "spring.ai.openai.chat.options.model=${CHAT_MODEL}",
    "spring.ai.retry.max-attempts=1"
})
class RubricAgreementSmokeTest {
    @Autowired
    ChatModel model;

    @Value("${CHAT_MODEL}")
    String modelName;

    record Answer(String question, List<TranscriptSpan> spans) {
    }

    static Map<String, Answer> readAnswers(Path file) throws Exception {
        Map<String, Answer> out = new LinkedHashMap<>();
        int n = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            n++;
            if (line.isBlank() || line.startsWith("#") || line.startsWith("answer_id")) {
                continue;
            }
            String[] c = line.split("\t", 6);
            if (c.length < 6) {
                throw new IllegalArgumentException("answers.tsv " + n + "번째 줄: 열이 6개가 아니다");
            }
            Answer a = out.computeIfAbsent(c[0].strip(), k -> new Answer(c[1].strip(), new ArrayList<>()));
            a.spans().add(new TranscriptSpan(c[2].strip(), Integer.parseInt(c[3].strip()), Integer.parseInt(c[4].strip()), c[5]));
        }
        return out;
    }

    static Map<String, Map<Cell, Verdict>> readRatings(Path file) throws Exception {
        Map<String, Map<Cell, Verdict>> byRater = new LinkedHashMap<>();
        int n = 0;
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            n++;
            if (line.isBlank() || line.startsWith("#") || line.startsWith("rater")) {
                continue;
            }
            String[] c = line.split(",", 4);
            if (c.length < 4) {
                throw new IllegalArgumentException("ratings.csv " + n + "번째 줄: 열이 4개가 아니다");
            }
            Cell cell = new Cell(c[1].strip(), RubricKey.valueOf(c[2].strip().toUpperCase(Locale.ROOT)));
            byRater.computeIfAbsent(c[0].strip(), k -> new HashMap<>())
                .put(cell, Verdict.valueOf(c[3].strip().toUpperCase(Locale.ROOT)));
        }
        return byRater;
    }

    private static String fmt(Double v) {
        return v == null ? "-" : String.format("%.2f", v);
    }

    @Test
    void humanAndLlmAgreement() throws Exception {
        Path dir = Path.of(System.getenv("RUBRIC_EVAL_DIR"));
        Map<String, Answer> answers = readAnswers(dir.resolve("answers.tsv"));
        Map<String, Map<Cell, Verdict>> raters = readRatings(dir.resolve("ratings.csv"));
        assertThat(raters).as("채점자는 두 명이어야 한다").hasSize(2);
        List<Map<Cell, Verdict>> humans = new ArrayList<>(raters.values());

        int repeat = Integer.parseInt(System.getenv().getOrDefault("FEEDBACK_REPEAT", "3"));
        var service = new LanguageFeedbackService(model, modelName);
        List<Map<Cell, Verdict>> runs = new ArrayList<>();
        for (int i = 0; i < repeat; i++) {
            Map<Cell, Verdict> run = new HashMap<>();
            for (var e : answers.entrySet()) {
                service.evaluate(e.getValue().question(), e.getValue().spans()).rubric()
                    .forEach(r -> run.put(new Cell(e.getKey(), r.key()), r.verdict()));
            }
            runs.add(run);
        }
        Map<Cell, Verdict> llm = RubricAgreement.majority(runs);
        Map<Cell, Verdict> agreed = RubricAgreement.consensus(humans.get(0), humans.get(1));

        System.out.println("RUBRIC_EVAL answers=" + answers.size() + " repeat=" + repeat + " model=" + modelName
            + " prompt=" + LanguageFeedbackService.PROMPT_VERSION);
        System.out.println("RUBRIC_EVAL 항목 | 사람-사람 일치·kappa | LLM-사람합의 일치·kappa(칸 수) | LLM 반복 일치");
        for (RubricKey k : RubricKey.values()) {
            var hh = RubricAgreement.pairs(humans.get(0), humans.get(1), k);
            var lh = RubricAgreement.pairs(llm, agreed, k);
            System.out.println("RUBRIC_EVAL " + k + " | " + fmt(RubricAgreement.percentAgreement(hh)) + " · "
                + fmt(RubricAgreement.cohenKappa(hh)) + " | " + fmt(RubricAgreement.percentAgreement(lh)) + " · "
                + fmt(RubricAgreement.cohenKappa(lh)) + " (" + lh.size() + ") | "
                + fmt(RubricAgreement.selfConsistency(runs, k)));
        }
    }
}
