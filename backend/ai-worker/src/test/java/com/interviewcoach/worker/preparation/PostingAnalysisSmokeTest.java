package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Request;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.time.Clock;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 공고 분석을 운영과 같은 Claude 경로로 잰다: 이미지에서 옮긴 공고 글의 핵심어 정확도·글자 2-gram F1(브라우저
 * Tesseract 측정과 같은 방식, docs/research/fe-01-preparation-import.md), 응답 시간, 검증을 통과한 질문 수.
 * <p>
 * POSTING_EVAL_DIR 에 공고 이미지(*.png·jpg·webp)와 정답 gt.json({"1.png": {"text", "keywords"}})을 둔다. 저장소에는 넣지 않는다.
 * gt.json 에 없는 이미지(또는 gt.json 이 없을 때)도 돌고, 핵심어·F1 은 "-" 로 쓴다.
 * 합성 공고 글 + 합성 이력서 사례(eval/posting-analysis-text.json)도 함께 돈다(실제 사람 이력서 아님).
 * 이미지마다 세 가지로 돈다: v1(직무 3개), v2 기본(자기소개·회사·직무·인성 5개), v2 최대(5가지 유형 8개 — 응답 시간 상한 확인).
 * 글 사례는 JSON 의 prompt·company·types·count 를 따른다(없으면 v2 기본).
 * 리포트에는 유형 분포, 버린 질문 수와 이유(금지 주제 forbidden_topic, 회사 사실 company_fact, 모욕 hostile 등), 응답 시간을 쓴다.
 * 유료라 RUN_POSTING_ANALYSIS_EVAL=true 일 때만 돈다. 호출 수 = (이미지 수 × 3 + 글 사례 수) × POSTING_EVAL_REPEAT(기본 2).
 * 결과는 build/reports/posting-analysis.md 에 쓴다.
 * <p>
 * POSTING_EVAL_REVIEW=true 면 {@link #comparesWithAndWithoutReview} 도 돈다: v2 사례(이미지는 기본 5개)를 검토 없음·있음
 * 두 경로로 번갈아 돌려 생성·검토 시간, 검토가 뺀 질문과 이유, 최종 유형 분포, 중복 쌍, 같은 주제 반복을 쓰고,
 * 사람 평가용 CSV(순서를 섞고 모드를 숨김)와 정답 키를 만든다. 호출 수 = (이미지 수 + v2 글 사례 수) × 반복 × 3
 * (검토 없음 1 + 검토 있음 2). 평가는 eval/question_review_score.py 로 계산한다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_POSTING_ANALYSIS_EVAL", matches = "true")
@SpringBootTest(properties = {
    "spring.ai.model.chat=anthropic",
    "spring.ai.anthropic.api-key=${ANTHROPIC_API_KEY}",
    "spring.ai.anthropic.chat.model=${ANTHROPIC_CHAT_MODEL:claude-haiku-4-5-20251001}"
})
class PostingAnalysisSmokeTest {
    @Autowired
    ChatModel shared;

    @Autowired
    org.springframework.core.env.Environment environment;

    /** 운영과 같은 공고 분석 전용 모델(호출 제한 30초, PreparationConfig.generationModel). */
    ChatModel model;

    @org.junit.jupiter.api.BeforeEach
    void preparationModel() {
        model = PreparationConfig.generationModel(shared, environment);
    }

    @Value("${spring.ai.anthropic.chat.model}")
    String modelName;

    record Case(String name, String prompt, Request request, String truth, List<String> keywords) {}

    static final List<String> DEFAULT_TYPES = List.of("intro", "company", "job", "personality");
    static final List<String> ALL_TYPES = List.of("intro", "company", "job", "personality", "pressure");

    @Test
    void measuresTranscriptionAndQuestions() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        List<Case> cases = cases(json);
        int repeat = Integer.parseInt(System.getenv().getOrDefault("POSTING_EVAL_REPEAT", "2"));
        measure(cases, repeat);
    }

    private static Result run(PostingAnalysisService service, Request request) {
        try {
            return service.analyze(request);
        } catch (RuntimeException e) {
            Throwable cause = e;
            while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
            return Result.failed(cause.getClass().getSimpleName());
        }
    }

    record Row(String caseName, String mode, int run, boolean finalQuestion, Question question, String verdict,
               int realistic, String rejectedBy, String reason) {}

    @Test
    @EnabledIfEnvironmentVariable(named = "POSTING_EVAL_REVIEW", matches = "true")
    void comparesWithAndWithoutReview() throws Exception {
        JsonMapper json = JsonMapper.builder().build();
        List<Case> cases = new ArrayList<>();
        Set<String> imagesSeen = new HashSet<>();
        for (Case c : cases(json)) {
            if (!PostingAnalysisService.PROMPT_VERSION.equals(c.prompt())) continue;
            // 이미지는 기본 요청(4유형 5개) 하나만: 8개를 골라도 이미지는 5개까지라 같은 요청이 된다
            if (c.truth() != null && !imagesSeen.add(c.name())) continue;
            cases.add(c);
        }
        int repeat = Integer.parseInt(System.getenv().getOrDefault("POSTING_EVAL_REPEAT", "2"));
        long seed = Long.parseLong(System.getenv().getOrDefault("POSTING_EVAL_SEED", String.valueOf(System.nanoTime())));
        var off = new PostingAnalysisService(model, modelName, PostingAnalysisService.PROMPT_VERSION);
        var reviewed = new PostingAnalysisService(model, modelName, PostingAnalysisService.PROMPT_VERSION,
            new QuestionReview(model), PostingAnalysisService.REVIEW_MAX_MS, Clock.systemUTC());

        StringBuilder report = new StringBuilder("# 질문 검토 단계 비교 실측\n\n- 모델: " + modelName + ", 반복: " + repeat
            + ", 검토 프롬프트: " + QuestionReview.PROMPT_VERSION + ", 섞기 seed: " + seed + "\n"
            + "- 기한: 사례마다 시작 + " + API_WAIT_MS + "ms(api 대기와 같게). 회차마다 검토 없음·있음 순서를 바꾼다.\n"
            + "- 중복 쌍: 같은 주제(QuestionOverlap.TOPICS)이거나 글자 2-gram F1 ≥ " + QuestionOverlap.SIMILAR_F1
            + ". 같은 주제 반복: 주제별 (질문 수 − 1).\n\n"
            + "| 사례 | 모드 | 회차 | 상태 | 검토 | 생성 ms | 검토 ms | 합계 ms | 질문(버림) | 유형 분포 | 중복 쌍 | 같은 주제 반복 | 버린 이유 |\n"
            + "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        StringBuilder details = new StringBuilder("\n## 질문\n");
        Map<String, List<Long>> totals = new TreeMap<>();
        Map<String, Integer> duplicates = new TreeMap<>();
        Map<String, Integer> repeats = new TreeMap<>();
        Map<String, Integer> statuses = new TreeMap<>();
        Map<String, Integer> failures = new LinkedHashMap<>();
        List<Row> rows = new ArrayList<>();
        for (Case c : cases) {
            for (int run = 1; run <= repeat; run++) {
                List<String> order = run % 2 == 1 ? List.of("off", "review") : List.of("review", "off");
                for (String mode : order) {
                    long started = System.currentTimeMillis();
                    Request r = c.request();
                    Request request = new Request(r.role(), r.posting_text(), r.resume_text(), r.images(),
                        started + API_WAIT_MS, r.company(), r.question_types(), r.question_count());
                    Result result = run("off".equals(mode) ? off : reviewed, request);
                    long ms = System.currentTimeMillis() - started;
                    if (!"OK".equals(result.status())) failures.merge(c.name() + " " + mode, 1, Integer::sum);
                    Map<String, Integer> distribution = new TreeMap<>();
                    result.questions().forEach(q -> distribution.merge(String.valueOf(q.type()), 1, Integer::sum));
                    int pairs = QuestionOverlap.duplicatePairs(result.questions());
                    Map<String, Integer> topics = QuestionOverlap.repeatedTopics(result.questions());
                    totals.computeIfAbsent(mode, k -> new ArrayList<>()).add(ms);
                    duplicates.merge(mode, pairs, Integer::sum);
                    repeats.merge(mode, topics.values().stream().mapToInt(Integer::intValue).sum(), Integer::sum);
                    if ("review".equals(mode)) statuses.merge(String.valueOf(result.review_status()), 1, Integer::sum);
                    Map<String, Integer> reasons = result.drop_reasons() == null ? Map.of() : result.drop_reasons();
                    report.append("| ").append(c.name()).append(" | ").append(mode).append(" | ").append(run)
                        .append(" | ").append(result.status()).append(result.error_code() == null ? "" : " " + result.error_code())
                        .append(" | ").append(result.review_status()).append(" | ").append(result.generate_ms())
                        .append(" | ").append(result.review_ms()).append(" | ").append(ms).append(" | ")
                        .append(result.questions().size()).append("(").append(result.dropped_questions()).append(") | ")
                        .append(distribution).append(" | ").append(pairs).append(" | ")
                        .append(topics.isEmpty() ? "-" : topics).append(" | ")
                        .append(reasons.isEmpty() ? "-" : reasons).append(" |\n");
                    details.append("\n### ").append(c.name()).append(" — ").append(mode).append(" ").append(run)
                        .append("회차 (").append(result.review_status()).append(")\n\n");
                    if (result.review_notes() == null || result.review_notes().isEmpty()) {
                        for (Question q : result.questions()) {
                            details.append("1. [").append(q.type()).append("] ").append(q.question()).append('\n');
                            rows.add(new Row(c.name(), mode, run, true, q, "-", 0, "", ""));
                        }
                    } else {
                        details.append("| 최종 | 유형 | 합산 | 나올 법함 | 뺀 기준 | 검토 이유 | 질문 |\n| --- | --- | --- | --- | --- | --- | --- |\n");
                        for (var note : result.review_notes()) {
                            Question q = result.questions().stream().filter(x -> x.question().equals(note.question()))
                                .findFirst().orElse(new Question(note.question(), "", "", "", note.type()));
                            String verdict = note.realistic() == 0 ? "-"
                                : note.rejected_by().isEmpty() && note.realistic() >= 3 ? "O" : "X";
                            rows.add(new Row(c.name(), mode, run, note.selected(), q, verdict, note.realistic(),
                                note.rejected_by(), note.reason()));
                            details.append("| ").append(note.selected() ? "O" : "-").append(" | ").append(note.type())
                                .append(" | ").append(note.score()).append(" | ").append(note.realistic()).append(" | ")
                                .append(note.rejected_by().isEmpty() ? "-" : note.rejected_by()).append(" | ")
                                .append(note.reason().replace("|", "/")).append(" | ")
                                .append(note.question().replace("|", "/")).append(" |\n");
                        }
                    }
                }
            }
        }
        report.append("\n## 모드별 합계\n\n| 모드 | 호출 | 평균 ms | 최대 ms | 중복 쌍 합 | 같은 주제 반복 합 |\n| --- | --- | --- | --- | --- | --- |\n");
        totals.forEach((mode, list) -> report.append("| ").append(mode).append(" | ").append(list.size()).append(" | ")
            .append(Math.round(list.stream().mapToLong(Long::longValue).average().orElse(0))).append(" | ")
            .append(list.stream().mapToLong(Long::longValue).max().orElse(0)).append(" | ")
            .append(duplicates.get(mode)).append(" | ").append(repeats.get(mode)).append(" |\n"));
        report.append("\n검토 상태: ").append(statuses).append('\n');
        report.append(details);
        Path dir = Path.of("build", "reports");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("question-review.md"), report.toString(), StandardCharsets.UTF_8);
        writeHumanEval(rows, seed, dir);
        System.out.println(report);
        assertThat(cases).isNotEmpty();
        assertThat(failures).as("실패 사례").isEmpty();
    }

    /** api 가 worker 답을 기다리는 시간(preparation.analysis.reply-timeout-ms 기본값). */
    static final long API_WAIT_MS = 35_000;

    /**
     * 사람 평가용 CSV(모드·사례를 숨기고 섞음)와 정답 키. 평가 행 = 두 모드의 최종 질문 + 검토가 고르지 않은 후보
     * (검토 판단과 사람 판단의 일치율을 재려면 검토가 X 로 본 질문도 사람이 봐야 한다).
     */
    static void writeHumanEval(List<Row> rows, long seed, Path dir) throws java.io.IOException {
        List<Row> shuffled = new ArrayList<>(rows);
        Collections.shuffle(shuffled, new Random(seed));
        StringBuilder eval = new StringBuilder("\uFEFFid,질문,유형,실제로_나올_법함(O/X),메모\n");
        StringBuilder key = new StringBuilder("\uFEFFid,사례,모드,회차,최종,검토_판단,나올_법함_점수,검토가_뺀_기준,검토_이유\n");
        for (int i = 0; i < shuffled.size(); i++) {
            Row row = shuffled.get(i);
            String id = String.format("q%03d", i + 1);
            eval.append(id).append(',').append(csv(row.question().question())).append(',')
                .append(csv(String.valueOf(row.question().type()))).append(",,\n");
            key.append(id).append(',').append(csv(row.caseName())).append(',').append(row.mode()).append(',')
                .append(row.run()).append(',').append(row.finalQuestion() ? "Y" : "N").append(',').append(row.verdict())
                .append(',').append(row.realistic()).append(',').append(csv(row.rejectedBy())).append(',')
                .append(csv(row.reason())).append('\n');
        }
        Files.writeString(dir.resolve("question-review-eval.csv"), eval.toString(), StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("question-review-key.csv"), key.toString(), StandardCharsets.UTF_8);
    }

    static String csv(String value) {
        String v = value == null ? "" : value.replace("\r", " ").replace("\n", " ");
        return "\"" + v.replace("\"", "\"\"") + "\"";
    }

    private List<Case> cases(JsonMapper json) throws java.io.IOException {
        List<Case> cases = new ArrayList<>();
        String dir = System.getenv("POSTING_EVAL_DIR");
        if (dir != null && !dir.isBlank()) {
            Path gt = Path.of(dir, "gt.json");
            JsonNode truth = Files.exists(gt) ? json.readTree(Files.readString(gt, StandardCharsets.UTF_8)) : null;
            for (String name : imageNames(Path.of(dir))) {
                byte[] image = Files.readAllBytes(Path.of(dir, name));
                JsonNode entry = truth == null ? null : truth.get(name);
                // 정답이 없는 이미지는 핵심어·F1 을 "-" 로 두고 시간·질문·검증만 낸다(truth 빈 문자열 = 이미지 사례)
                List<String> keywords = new ArrayList<>();
                if (entry != null) entry.get("keywords").forEach(k -> keywords.add(k.asString()));
                List<String> images = List.of(Base64.getEncoder().encodeToString(image));
                String text = entry == null ? "" : entry.get("text").asString();
                cases.add(new Case(name, PostingAnalysisService.PROMPT_V1,
                    new Request("", "", "", images, 0), text, keywords));
                cases.add(new Case(name, PostingAnalysisService.PROMPT_VERSION,
                    new Request("", "", "", images, 0, "", DEFAULT_TYPES, 5), text, keywords));
                cases.add(new Case(name, PostingAnalysisService.PROMPT_VERSION,
                    new Request("", "", "", images, 0, "", ALL_TYPES, QuestionPlan.MAX_COUNT), text, keywords));
            }
        }
        JsonNode synthetic = json.readTree(getClass().getResourceAsStream("/eval/posting-analysis-text.json"));
        for (JsonNode c : synthetic) {
            List<String> types = new ArrayList<>();
            if (c.has("types")) c.get("types").forEach(t -> types.add(t.asString()));
            cases.add(new Case(c.get("name").asString(),
                c.has("prompt") ? c.get("prompt").asString() : PostingAnalysisService.PROMPT_VERSION,
                new Request(c.get("role").asString(), c.get("posting").asString(), c.get("resume").asString(), null, 0,
                    c.has("company") ? c.get("company").asString() : "", types.isEmpty() ? DEFAULT_TYPES : types,
                    c.has("count") ? c.get("count").asInt() : 5), null, List.of()));
        }
        return cases;
    }

    private void measure(List<Case> cases, int repeat) throws Exception {
        Map<String, PostingAnalysisService> services = Map.of(
            PostingAnalysisService.PROMPT_V1, new PostingAnalysisService(model, modelName, PostingAnalysisService.PROMPT_V1),
            PostingAnalysisService.PROMPT_VERSION, new PostingAnalysisService(model, modelName));

        StringBuilder report = new StringBuilder("# 공고 분석 실측\n\n- 모델: " + modelName + ", 반복: " + repeat + "\n"
            + "- 유형·개수: v1 은 직무 3개 고정. 유형 분포는 검증을 통과한 질문 기준, 버린 이유는 모델이 만든 뒤 코드가 버린 질문.\n\n"
            + "| 사례 | 프롬프트 | 요청(유형/개수) | 회차 | 상태 | 시간(ms) | 옮긴 글자 | 핵심어 | 2-gram F1 | 요건(버림) | 질문(버림) | 유형 분포 | 버린 이유 |\n"
            + "| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |\n");
        Map<String, Integer> totalReasons = new TreeMap<>();
        StringBuilder details = new StringBuilder("\n## 질문\n");
        Map<String, Integer> failures = new LinkedHashMap<>();
        for (Case c : cases) {
            for (int run = 1; run <= repeat; run++) {
                long started = System.currentTimeMillis();
                Result result = run(services.get(c.prompt()), c.request());
                long ms = System.currentTimeMillis() - started;
                if (!"OK".equals(result.status())) failures.merge(c.name(), 1, Integer::sum);
                String keywordScore = "-";
                String f1 = "-";
                if (c.truth() != null && !c.truth().isEmpty() && "OK".equals(result.status())) {
                    String got = PostingAnalysisValidator.normalize(result.posting_text());
                    long hit = c.keywords().stream().filter(k -> got.contains(PostingAnalysisValidator.normalize(k))).count();
                    keywordScore = hit + "/" + c.keywords().size();
                    f1 = String.format("%.3f", bigramF1(PostingAnalysisValidator.normalize(c.truth()), got));
                }
                Map<String, Integer> distribution = new TreeMap<>();
                result.questions().forEach(q -> distribution.merge(String.valueOf(q.type()), 1, Integer::sum));
                Map<String, Integer> reasons = result.drop_reasons() == null ? Map.of() : result.drop_reasons();
                reasons.forEach((k, v) -> totalReasons.merge(k, v, Integer::sum));
                String requested = PostingAnalysisService.PROMPT_V1.equals(c.prompt()) ? "job/3"
                    : String.join(",", c.request().question_types()) + "/" + c.request().question_count();
                report.append("| ").append(c.name()).append(" | ").append(c.prompt().replace("posting-analysis-", ""))
                    .append(" | ").append(requested).append(" | ").append(run).append(" | ")
                    .append(result.status()).append(result.error_code() == null ? "" : " " + result.error_code())
                    .append(" | ").append(ms).append(" | ").append(result.posting_text().length()).append(" | ")
                    .append(keywordScore).append(" | ").append(f1).append(" | ")
                    .append(result.requirements().size()).append("(").append(result.dropped_requirements()).append(") | ")
                    .append(result.questions().size()).append("(").append(result.dropped_questions()).append(") | ")
                    .append(distribution).append(" | ").append(reasons.isEmpty() ? "-" : reasons).append(" |\n");
                details.append("\n### ").append(c.name()).append(" (").append(c.prompt()).append(", ").append(requested)
                    .append(") ").append(run).append("회차 — 직무: ")
                    .append(result.role()).append(" / 후보: ").append(result.roles()).append("\n\n요건:\n");
                result.requirements().forEach(r -> details.append("- ").append(r).append('\n'));
                details.append("\n질문:\n");
                for (Question q : result.questions()) {
                    details.append("1. [").append(q.type()).append("] ").append(q.question())
                        .append("\n   - 요건: ").append(q.requirement())
                        .append("\n   - 근거: ").append(q.evidence())
                        .append(q.resume_evidence().isEmpty() ? "" : "\n   - 이력서 근거: " + q.resume_evidence()).append('\n');
                }
                if (c.truth() != null && run == 1 && PostingAnalysisService.PROMPT_V1.equals(c.prompt())) {
                    details.append("\n옮긴 글(1회차):\n\n```\n").append(result.posting_text()).append("\n```\n");
                }
            }
        }
        report.append("\n버린 이유 합계: ").append(totalReasons.isEmpty() ? "없음" : totalReasons).append('\n');
        report.append(details);
        Path out = Path.of("build", "reports", "posting-analysis.md");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report.toString(), StandardCharsets.UTF_8);
        System.out.println(report);
        assertThat(cases).isNotEmpty();
        assertThat(failures).as("실패 사례").isEmpty();
    }

    /** 평가 폴더의 공고 이미지 이름(이름순). gt.json 에 정답이 없어도 돈다. */
    static List<String> imageNames(Path dir) throws java.io.IOException {
        try (var files = Files.list(dir)) {
            return files.map(path -> path.getFileName().toString())
                .filter(name -> name.matches("(?i).+\\.(png|jpe?g|webp)$")).sorted().toList();
        }
    }

    /** 순서를 보지 않는 글자 2-gram F1. */
    static double bigramF1(String truth, String got) {
        Map<String, Integer> a = bigrams(truth);
        Map<String, Integer> b = bigrams(got);
        int overlap = 0;
        for (var entry : a.entrySet()) overlap += Math.min(entry.getValue(), b.getOrDefault(entry.getKey(), 0));
        int na = a.values().stream().mapToInt(Integer::intValue).sum();
        int nb = b.values().stream().mapToInt(Integer::intValue).sum();
        if (na == 0 || nb == 0 || overlap == 0) return 0;
        double precision = (double) overlap / nb;
        double recall = (double) overlap / na;
        return 2 * precision * recall / (precision + recall);
    }

    private static Map<String, Integer> bigrams(String text) {
        Map<String, Integer> out = new HashMap<>();
        int[] cps = text.codePoints().toArray();
        for (int i = 0; i + 1 < cps.length; i++) out.merge(new String(cps, i, 2), 1, Integer::sum);
        return out;
    }
}
