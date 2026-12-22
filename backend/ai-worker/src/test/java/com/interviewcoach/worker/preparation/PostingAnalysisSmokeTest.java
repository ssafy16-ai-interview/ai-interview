package com.interviewcoach.worker.preparation;

import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Question;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Request;
import com.interviewcoach.worker.preparation.PostingAnalysisMessages.Result;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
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
        int repeat = Integer.parseInt(System.getenv().getOrDefault("POSTING_EVAL_REPEAT", "2"));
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
                Result result;
                try {
                    result = services.get(c.prompt()).analyze(c.request());
                } catch (RuntimeException e) {
                    Throwable cause = e;
                    while (cause.getCause() != null && cause.getCause() != cause) cause = cause.getCause();
                    result = Result.failed(cause.getClass().getSimpleName());
                }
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
