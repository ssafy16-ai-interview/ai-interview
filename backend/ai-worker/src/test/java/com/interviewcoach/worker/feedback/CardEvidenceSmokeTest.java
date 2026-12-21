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
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI-03: 고칠 점 카드에 검증된 근거 발화가 붙는 비율을 이전 프롬프트(v4)와 현재 프롬프트에서 나란히 잰다.
 * 판정이 프롬프트 변경으로 흔들리지 않았는지도 같은 프롬프트 반복 일치와 비교해 본다.
 * 답변은 합성 문장이다(eval/card-evidence-answers.tsv, 실제 사람 발화 아님).
 * 운영과 같은 Claude 경로로 잰다. LLM 호출 = 답변 수 × 2(프롬프트) × CARD_EVAL_REPEAT(기본 2).
 * 유료라 RUN_CARD_EVIDENCE_EVAL=true 일 때만 돈다. 결과는 build/reports/card-evidence.md 에도 쓴다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_CARD_EVIDENCE_EVAL", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.chat=anthropic",
    "spring.ai.anthropic.api-key=${ANTHROPIC_API_KEY}",
    "spring.ai.anthropic.chat.model=${ANTHROPIC_CHAT_MODEL:claude-haiku-4-5-20251001}"
})
class CardEvidenceSmokeTest {
    static final String PREVIOUS = "language-feedback-v4";

    @Autowired
    ChatModel model;

    @Value("${spring.ai.anthropic.chat.model}")
    String modelName;

    /** 한 번의 평가 결과에서 집계에 쓰는 것만 남긴다. */
    record Run(Map<Cell, Verdict> verdicts, int answers, int failures, int cards, int cardsWithEvidence,
               int answersWithoutCards, int followups, int plainCards, List<String> details) {
    }

    @Test
    void cardEvidenceRateBeforeAndAfter() throws Exception {
        Path file = Path.of(getClass().getResource("/eval/card-evidence-answers.tsv").toURI());
        Map<String, RubricAgreementSmokeTest.Answer> answers = RubricAgreementSmokeTest.readAnswers(file);
        int repeat = Integer.parseInt(System.getenv().getOrDefault("CARD_EVAL_REPEAT", "2"));

        Map<String, List<Run>> runs = new LinkedHashMap<>();
        for (String version : List.of(PREVIOUS, LanguageFeedbackService.PROMPT_VERSION)) {
            var service = new LanguageFeedbackService(model, modelName, version);
            for (int i = 0; i < repeat; i++) {
                runs.computeIfAbsent(version, k -> new ArrayList<>()).add(run(service, answers));
            }
        }

        List<String> out = new ArrayList<>();
        out.add("# 고칠 점 카드 근거 실측");
        out.add("");
        out.add("model=" + modelName + " answers=" + answers.size() + " repeat=" + repeat + " (합성 답변)");
        out.add("");
        out.add("| 프롬프트 | 호출 성공/전체 | 카드 | 근거 있는 카드 | 비율 | 카드 0개 답변 | 꼬리질문 있음 | 반말로 끝난 카드 | 같은 프롬프트 반복 판정 일치 |");
        out.add("|---|---|---|---|---|---|---|---|---|");
        for (var e : runs.entrySet()) {
            int ok = 0, all = 0, cards = 0, withEvidence = 0, noCards = 0, followups = 0, plain = 0;
            for (Run r : e.getValue()) {
                all += r.answers();
                ok += r.answers() - r.failures();
                cards += r.cards();
                withEvidence += r.cardsWithEvidence();
                noCards += r.answersWithoutCards();
                followups += r.followups();
                plain += r.plainCards();
            }
            out.add("| " + e.getKey() + " | " + ok + "/" + all + " | " + cards + " | " + withEvidence + " | "
                + pct(withEvidence, cards) + " | " + noCards + " | " + followups + " | " + plain + " | "
                + agreement(e.getValue().get(0).verdicts(), e.getValue().get(e.getValue().size() - 1).verdicts()) + " |");
        }
        out.add("");
        out.add("이전과 현재 프롬프트 첫 회 판정 일치: "
            + agreement(runs.get(PREVIOUS).get(0).verdicts(), runs.get(LanguageFeedbackService.PROMPT_VERSION).get(0).verdicts()));
        out.add("");
        out.add("## 이전과 현재 프롬프트에서 판정이 달라진 칸(첫 회)");
        Map<Cell, Verdict> before = runs.get(PREVIOUS).get(0).verdicts();
        Map<Cell, Verdict> after = runs.get(LanguageFeedbackService.PROMPT_VERSION).get(0).verdicts();
        before.keySet().stream().filter(after::containsKey).filter(c -> before.get(c) != after.get(c))
            .sorted(java.util.Comparator.comparing(Cell::answerId).thenComparing(Cell::key))
            .forEach(c -> out.add("- " + c.answerId() + " " + c.key() + ": " + before.get(c) + " → " + after.get(c)));
        out.add("");
        out.add("## 판정 분포(첫 회)");
        for (var e : runs.entrySet()) {
            Map<Verdict, Long> dist = e.getValue().get(0).verdicts().values().stream()
                .collect(Collectors.groupingBy(v -> v, () -> new EnumMap<>(Verdict.class), Collectors.counting()));
            out.add("- " + e.getKey() + ": " + dist);
        }
        for (var e : runs.entrySet()) {
            out.add("");
            out.add("## 카드와 근거(" + e.getKey() + ", 첫 회)");
            out.addAll(e.getValue().get(0).details());
        }

        String report = String.join("\n", out) + "\n";
        Path target = Path.of("build", "reports", "card-evidence.md");
        Files.createDirectories(target.getParent());
        Files.writeString(target, report, StandardCharsets.UTF_8);
        report.lines().forEach(line -> System.out.println("CARD_EVAL " + line));

        assertThat(runs.values().stream().flatMap(List::stream).mapToInt(r -> r.answers() - r.failures()).sum())
            .as("실측 호출이 하나도 성공하지 않았다").isPositive();
    }

    private static Run run(LanguageFeedbackService service, Map<String, RubricAgreementSmokeTest.Answer> answers) {
        Map<Cell, Verdict> verdicts = new HashMap<>();
        int failures = 0, cards = 0, withEvidence = 0, noCards = 0, followups = 0, plain = 0;
        List<String> details = new ArrayList<>();
        for (var e : answers.entrySet()) {
            LanguageFeedback f;
            try {
                f = service.evaluate(e.getValue().question(), e.getValue().spans());
            } catch (RuntimeException ex) {
                failures++;
                details.add("- " + e.getKey() + ": 호출 실패 " + ex.getClass().getSimpleName());
                continue;
            }
            f.rubric().forEach(r -> verdicts.put(new Cell(e.getKey(), r.key()), r.verdict()));
            cards += f.cards().size();
            if (f.cards().isEmpty()) {
                noCards++;
                details.add("- " + e.getKey() + ": 카드 없음");
            }
            if (f.followup() != null) {
                followups++;
            }
            for (var c : f.cards()) {
                if (!c.evidence().isEmpty()) {
                    withEvidence++;
                }
                if (plainEnding(c.observation()) || plainEnding(c.explanation()) || plainEnding(c.suggestion())) {
                    plain++;
                }
                String cited = c.evidence().stream().map(s -> s.id() + " \"" + s.text() + "\"")
                    .collect(Collectors.joining(", "));
                details.add("- " + e.getKey() + " · " + c.observation() + " → " + (cited.isEmpty() ? "(근거 없음)" : cited));
            }
        }
        return new Run(verdicts, answers.size(), failures, cards, withEvidence, noCards, followups, plain, details);
    }

    /** "~없다."처럼 반말로 끝나는 문장. "~습니다", "~요"는 존댓말로 본다. */
    static boolean plainEnding(String text) {
        String t = text == null ? "" : text.strip().replaceAll("[.!?。\\s]+$", "");
        return t.endsWith("다") && !t.endsWith("니다");
    }

    private static String pct(int part, int whole) {
        return whole == 0 ? "-" : String.format("%.0f%%", 100.0 * part / whole);
    }

    /** 두 실행에서 모두 판정된 칸 중 판정이 같은 비율. */
    private static String agreement(Map<Cell, Verdict> a, Map<Cell, Verdict> b) {
        int same = 0, both = 0;
        for (var e : a.entrySet()) {
            Verdict other = b.get(e.getKey());
            if (other == null) {
                continue;
            }
            both++;
            if (other == e.getValue()) {
                same++;
            }
        }
        return both == 0 ? "-" : same + "/" + both + " (" + pct(same, both) + ")";
    }
}
