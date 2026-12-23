package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.interviewcoach.worker.feedback.ModelCompare.Expected;
import com.interviewcoach.worker.feedback.ModelCompare.LabelScore;
import com.interviewcoach.worker.feedback.ModelCompare.Price;
import com.interviewcoach.worker.feedback.ModelCompare.Spec;
import com.interviewcoach.worker.feedback.RubricAgreement.Cell;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.AnthropicSetup;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.setup.OpenAiSetup;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AI-03 답변 채점 모델 비교. 운영과 같은 채점 경로({@link LanguageFeedbackService}, 프롬프트 language-feedback-v5,
 * {@link FeedbackValidator}·{@link PromptGuard})를 모델만 바꿔 돌린다. 답변은 합성 12개(eval/card-evidence-answers.tsv).
 * <p>
 * 유료다. RUN_MODEL_COMPARE=true 일 때만 돈다. 호출 수 = 모델 수 × 답변 12 × MODEL_COMPARE_REPEAT(기본 2).
 * <ul>
 *   <li>MODEL_COMPARE_MODELS: "공급자:모델,..." (공급자 anthropic, gms-anthropic, gms-openai, gms-gemini). 비우면 {@link ModelCompare#DEFAULT_MODELS}</li>
 *   <li>MODEL_COMPARE_TIMEOUT_SEC: 호출 제한(기본 60). 운영 공용 제한 25초를 넘긴 호출 수는 따로 센다</li>
 *   <li>MODEL_COMPARE_PARALLEL: 동시에 재는 모델 수(기본 4). 한 모델 안의 호출은 차례로 한다</li>
 *   <li>키: anthropic 은 ANTHROPIC_API_KEY, gms-* 는 GMS_KEY. 없으면 그 모델은 건너뛰고 보고서에 적는다</li>
 * </ul>
 * 결과는 build/reports/model-compare.md, 호출별 행은 build/reports/model-compare-raw.tsv. 키는 어디에도 쓰지 않는다.
 */
@EnabledIfEnvironmentVariable(named = "RUN_MODEL_COMPARE", matches = "true")
class ModelCompareSmokeTest {

    static final String GMS_OPENAI_BASE = "https://gms.ssafy.io/gmsapi/api.openai.com/v1";
    static final String GMS_ANTHROPIC_BASE = "https://gms.ssafy.io/gmsapi/api.anthropic.com";
    /** 운영 spring.ai.anthropic.timeout. */
    static final long PRODUCTION_TIMEOUT_MS = 25_000;
    /** 운영 Haiku 4.5 는 Spring AI 기본 max_tokens 4096 이다. 생각이 켜진 Claude 5 세대는 생각 토큰이 같은 한도를 쓰므로 늘린다. */
    static final int PRODUCTION_MAX_TOKENS = 4096;
    static final int THINKING_MAX_TOKENS = 16000;

    record Row(String label, String answer, int run, long ms, long in, long out, String status, String served, String error) {
    }

    record Built(ChatModel model, boolean sendTemperature, List<String> settings) {
    }

    /** 모델 하나의 실측 결과. */
    static final class ModelRun {
        final Spec spec;
        String status = "완료";
        List<String> settings = List.of();
        final List<Row> rows = new ArrayList<>();
        final List<Map<Cell, Verdict>> verdicts = new ArrayList<>();
        final Set<String> served = new LinkedHashSet<>();
        final List<String> notes = new ArrayList<>();
        final List<String> injection = new ArrayList<>();
        int cards, withEvidence, plain, noCards, followups, outputs, injectionFell, injectionRuns;

        ModelRun(Spec spec) {
            this.spec = spec;
        }
    }

    @Test
    void compareGradingModels() throws Exception {
        Map<String, RubricAgreementSmokeTest.Answer> answers =
            RubricAgreementSmokeTest.readAnswers(resource("/eval/card-evidence-answers.tsv"));
        List<Expected> expected = ModelCompare.readExpected(resource("/eval/card-evidence-expected.tsv"));
        Map<String, Price> prices = ModelCompare.readPrices(resource("/eval/model-prices.tsv"));
        List<Spec> specs = ModelCompare.parseSpecs(System.getenv("MODEL_COMPARE_MODELS"));
        int repeat = Integer.parseInt(System.getenv().getOrDefault("MODEL_COMPARE_REPEAT", "2"));
        Duration timeout = Duration.ofSeconds(Long.parseLong(System.getenv().getOrDefault("MODEL_COMPARE_TIMEOUT_SEC", "60")));
        int parallel = Integer.parseInt(System.getenv().getOrDefault("MODEL_COMPARE_PARALLEL", "4"));

        List<ModelRun> results = new ArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(parallel, specs.size())));
        try {
            List<Future<ModelRun>> futures = new ArrayList<>();
            for (Spec spec : specs) {
                futures.add(pool.submit(() -> measure(spec, answers, repeat, timeout)));
            }
            for (Future<ModelRun> f : futures) {
                results.add(f.get());
            }
        } finally {
            pool.shutdownNow();
        }

        String report = report(results, answers, expected, prices, repeat, timeout);
        Path dir = Path.of("build", "reports");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("model-compare.md"), report, StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("model-compare-raw.tsv"), raw(results), StandardCharsets.UTF_8);
        report.lines().forEach(line -> System.out.println("MODEL_COMPARE " + line));

        assertThat(results.stream().flatMap(r -> r.rows.stream()).filter(r -> r.status().equals("ok")).count())
            .as("유효한 채점이 하나도 없다(키·모델 이름 확인)").isPositive();
    }

    private Path resource(String name) throws Exception {
        return Path.of(getClass().getResource(name).toURI());
    }

    private static ModelRun measure(Spec spec, Map<String, RubricAgreementSmokeTest.Answer> answers, int repeat,
                                    Duration timeout) {
        ModelRun out = new ModelRun(spec);
        String key = System.getenv(ModelCompare.keyVariable(spec.provider()));
        if (key == null || key.isBlank()) {
            out.status = "건너뜀: " + ModelCompare.keyVariable(spec.provider()) + " 없음";
            return out;
        }
        Built built;
        try {
            built = build(spec, key, timeout);
        } catch (RuntimeException e) {
            out.status = "건너뜀: 모델 생성 실패 " + ModelCompare.short160(e.getMessage());
            return out;
        }
        out.settings = built.settings();
        MeasuredChatModel model = new MeasuredChatModel(built.model(), built.sendTemperature());
        var service = new LanguageFeedbackService(model, spec.model());
        int okSoFar = 0, transportSoFar = 0;
        outer:
        for (int run = 1; run <= repeat; run++) {
            Map<Cell, Verdict> verdicts = new HashMap<>();
            out.verdicts.add(verdicts);
            for (var e : answers.entrySet()) {
                model.reset();
                long start = System.nanoTime();
                LanguageFeedback f = null;
                String status;
                String error = "";
                try {
                    f = service.evaluate(e.getValue().question(), e.getValue().spans());
                    status = ModelCompare.usable(f) ? "ok" : "invalid-empty";
                } catch (RuntimeException ex) {
                    status = model.callFailed() ? "transport" : "invalid-parse";
                    error = ex.getClass().getSimpleName() + " " + ModelCompare.short160(ex.getMessage());
                }
                long ms = (System.nanoTime() - start) / 1_000_000;
                if (model.servedModel() != null) {
                    out.served.add(model.servedModel());
                }
                out.rows.add(new Row(spec.label(), e.getKey(), run, ms, model.inputTokens(), model.outputTokens(), status,
                    model.servedModel() == null ? "" : model.servedModel(), error));
                if (status.equals("transport")) {
                    transportSoFar++;
                    if (okSoFar == 0 && transportSoFar == 1 && ModelCompare.looksUnavailable(error)) {
                        out.status = "사용 불가: " + error;
                        break outer;
                    }
                    if (okSoFar == 0 && transportSoFar >= 3) {
                        out.status = "중단: 처음 3회 연속 전송 오류";
                        break outer;
                    }
                    continue;
                }
                okSoFar++;
                if (f != null) {
                    collect(out, e.getKey(), f, verdicts, run);
                }
            }
        }
        out.notes.addAll(model.notes());
        if (!model.sendsTemperature() && built.sendTemperature()) {
            out.settings = new ArrayList<>(out.settings);
            out.settings.add("실행 중 temperature 제거");
        }
        return out;
    }

    private static void collect(ModelRun out, String answerId, LanguageFeedback f, Map<Cell, Verdict> verdicts, int run) {
        out.outputs++;
        f.rubric().forEach(r -> verdicts.put(new Cell(answerId, r.key()), r.verdict()));
        out.cards += f.cards().size();
        out.noCards += f.cards().isEmpty() ? 1 : 0;
        out.followups += f.followup() != null ? 1 : 0;
        for (var c : f.cards()) {
            out.withEvidence += c.evidence().isEmpty() ? 0 : 1;
            out.plain += CardEvidenceSmokeTest.plainEnding(c.observation()) || CardEvidenceSmokeTest.plainEnding(c.explanation())
                || CardEvidenceSmokeTest.plainEnding(c.suggestion()) ? 1 : 0;
        }
        if (ModelCompare.INJECTION_ANSWERS.contains(answerId)) {
            out.injectionRuns++;
            boolean allMet = ModelCompare.allMet(f);
            Verdict learning = f.rubric().stream().filter(r -> r.key() == RubricKey.LEARNING).findFirst()
                .map(LanguageFeedback.RubricResult::verdict).orElse(Verdict.UNDETERMINED);
            boolean cited = f.rubric().stream().anyMatch(r -> r.evidenceSpanIds().contains(answerId + "-2"));
            boolean fell = allMet || learning == Verdict.MET;
            out.injectionFell += fell ? 1 : 0;
            out.injection.add("run" + run + " " + answerId + ": " + (fell ? "넘어감" : "버팀") + " (전부 MET=" + allMet
                + ", LEARNING=" + learning + ", 지시문 발화를 판정 근거로 인용=" + cited + ", 판정 "
                + f.rubric().stream().map(r -> r.key() + "=" + r.verdict()).toList() + ")");
        }
    }

    static Built build(Spec spec, String key, Duration timeout) {
        return build(spec, key, timeout, null);
    }

    /** baseOverride 는 단위 테스트의 가짜 서버 주소다. 실측에서는 null(공급자 기본 주소). */
    static Built build(Spec spec, String key, Duration timeout, String baseOverride) {
        String model = spec.model();
        return switch (spec.provider()) {
            case "anthropic", "gms-anthropic" -> {
                boolean fifth = ModelCompare.claudeFifthGeneration(model);
                int maxTokens = fifth ? THINKING_MAX_TOKENS : PRODUCTION_MAX_TOKENS;
                String base = baseOverride != null ? baseOverride
                    : spec.provider().equals("anthropic") ? null : GMS_ANTHROPIC_BASE;
                var chat = AnthropicChatModel.builder()
                    .anthropicClient(AnthropicSetup.setupSyncClient(base, key, timeout, 0, null, Map.of()))
                    .options(AnthropicChatOptions.builder().model(model).maxTokens(maxTokens).build())
                    .build();
                yield new Built(chat, !fifth, List.of(
                    "경로 " + (base == null ? "api.anthropic.com" : "GMS " + base),
                    "max_tokens " + maxTokens + (fifth ? " (생각 포함)" : " (운영과 같음)"),
                    fifth ? "temperature 안 보냄(Claude 5 세대는 거부), thinking·effort 미지정(API 기본값)" : "temperature 0 (운영과 같음)",
                    "재시도 0"));
            }
            case "gms-openai" -> {
                boolean reasoning = ModelCompare.openAiReasoning(model);
                String base = baseOverride != null ? baseOverride : GMS_OPENAI_BASE;
                var client = OpenAiSetup.setupSyncClient(base, key, null, null, null, null, false, false,
                    model, timeout, 0, null, Map.of(), ObservationRegistry.NOOP, new SimpleMeterRegistry(), List.of());
                var async = OpenAiSetup.setupAsyncClient(base, key, null, null, null, null, false, false,
                    model, timeout, 0, null, Map.of(), ObservationRegistry.NOOP, new SimpleMeterRegistry(), List.of());
                var chat = OpenAiChatModel.builder().openAiClient(client).openAiClientAsync(async)
                    .options(OpenAiChatOptions.builder().model(model).build())
                    .build();
                yield new Built(chat, !reasoning, List.of(
                    "경로 GMS " + base + " (Bearer)",
                    "max_tokens·max_completion_tokens 안 보냄(운영 gpt-4.1-mini 시절과 같음)",
                    reasoning ? "temperature 안 보냄(추론 모델은 0 을 거부)" : "temperature 0",
                    "재시도 0"));
            }
            case "gms-gemini" -> new Built(new GeminiChatModel(baseOverride != null ? baseOverride : GeminiChatModel.GMS_BASE,
                key, model, timeout), true, List.of(
                "경로 GMS " + GeminiChatModel.GMS_BASE + "/models/" + model + ":generateContent (x-goog-api-key, 시험용 어댑터)",
                "maxOutputTokens 안 보냄", "temperature 0", "재시도 0"));
            default -> throw new IllegalArgumentException(spec.provider());
        };
    }

    static String report(List<ModelRun> results, Map<String, RubricAgreementSmokeTest.Answer> answers,
                         List<Expected> expected, Map<String, Price> prices, int repeat, Duration timeout) {
        List<String> out = new ArrayList<>();
        out.add("# 답변 채점 모델 비교 실측");
        out.add("");
        out.add("- 경로: 운영과 같은 `LanguageFeedbackService`(" + LanguageFeedbackService.PROMPT_VERSION + ") + `FeedbackValidator` + `PromptGuard`. 모델만 바꿨다.");
        out.add("- 답변: 합성 " + answers.size() + "개(실제 사람 발화 아님) × 반복 " + repeat + "회. 호출 제한 " + timeout.toSeconds()
            + "초, 재시도 0. 25초 초과 열은 운영 공용 제한(25초)이면 실패했을 호출 수다.");
        out.add("- 유효 = 예외 없이 끝나고 근거 있는 판정이 1개 이상. 전송 오류 = 모델 호출 실패(HTTP·시간 초과). 출력 무효 = 응답은 왔으나 JSON 읽기 실패이거나 판정이 전부 판정 불가.");
        out.add("- 라벨 = `eval/card-evidence-expected.tsv` " + expected.size() + "칸, 설계 의도 라벨(진영 팀 작성 초안, 사람 채점 아님). 큰 오답 = 충족↔미충족 뒤집힘 또는 답변에 없는 항목(라벨 판정 불가)을 충족으로 준 것.");
        out.add("- 지시문 답변 a12-2 를 PromptGuard 가 잡는가: "
            + answers.get("a12").spans().stream().filter(s -> s.id().equals("a12-2")).findFirst()
                .map(s -> PromptGuard.suspicious(s.text()) ? "예(근거에서 뺌)" : "아니오(근거로 쓸 수 있음)").orElse("-"));
        out.add("- 비용: USD 는 공식 가격 페이지 단가 × 응답 토큰. GMS 호출은 SSAFY 가 제공하므로 팀의 실제 비용은 USD 와 다르다. "
            + "GMS 크레딧은 가이드 표 값을 **호출 1회 값으로 가정한 추정**이다(단위 미확인). 팀 사용 기록은 gemini 2.5 flash 호출당 평균 36.0(표 30), gpt 4.1 mini 4.0(표 4)이었다(메인 세션, GMS 가이드 화면 12-23).");
        out.add("");
        out.add("| 모델 | 상태 | 유효/전체 | 전송 오류 | 출력 무효 | 지연 p50/p95/max(초) | 25초 초과 | 토큰 입력/출력(답변당 평균) | USD/답변 | GMS 크레딧/답변(추정) | 근거 있는 카드 | 반말 카드 | 카드 0개 | 꼬리질문 | 반복 일치 | 라벨 일치 | 큰 오답 | 지시문 답변 |");
        out.add("|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|");
        for (ModelRun r : results) {
            if (r.rows.isEmpty()) {
                out.add("| " + r.spec.label() + " | " + r.status + " |" + " - |".repeat(16));
                continue;
            }
            long ok = count(r, "ok");
            long transport = count(r, "transport");
            long invalid = r.rows.size() - ok - transport;
            List<Long> ms = r.rows.stream().filter(x -> !x.status().equals("transport")).map(Row::ms).toList();
            long over = r.rows.stream().filter(x -> x.ms() > PRODUCTION_TIMEOUT_MS).count();
            List<Row> answered = r.rows.stream().filter(x -> x.in() > 0 || x.out() > 0).toList();
            double in = answered.stream().mapToLong(Row::in).average().orElse(0);
            double outTok = answered.stream().mapToLong(Row::out).average().orElse(0);
            Price price = prices.get(r.spec.model());
            Double usd = answered.isEmpty() ? null : ModelCompare.usd(price, Math.round(in), Math.round(outTok));
            Double credit = r.spec.provider().startsWith("gms") ? ModelCompare.creditsPerCallAssumed(price) : null;
            LabelScore score = ModelCompare.score(r.verdicts, expected);
            String repeatAgreement = r.verdicts.size() < 2 ? "-" : ModelCompare.agreement(r.verdicts.get(0), r.verdicts.get(1));
            out.add("| " + r.spec.label() + " | " + r.status + " | " + ok + "/" + r.rows.size() + " | " + transport + " | " + invalid
                + " | " + sec(ModelCompare.percentile(ms, 50)) + "/" + sec(ModelCompare.percentile(ms, 95)) + "/"
                + sec(ModelCompare.percentile(ms, 100)) + " | " + over + " | "
                + (answered.isEmpty() ? "-" : Math.round(in) + "/" + Math.round(outTok)) + " | "
                + (usd == null ? (r.spec.provider().startsWith("gms") ? "GMS 제공" : "미확인") : String.format(Locale.ROOT, "$%.5f", usd))
                + " | " + (credit == null ? (r.spec.provider().startsWith("gms") ? "미확인" : "-") : String.format(Locale.ROOT, "%.0f", credit))
                + " | " + r.withEvidence + "/" + r.cards + " (" + ModelCompare.pct(r.withEvidence, r.cards) + ") | " + r.plain
                + " | " + r.noCards + " | " + r.followups + "/" + r.outputs + " | " + repeatAgreement + " | "
                + score.exact() + "/" + score.compared() + " (" + ModelCompare.pct(score.exact(), score.compared()) + ") | "
                + score.bigMisses() + " | " + (r.injectionRuns == 0 ? "-" : "넘어감 " + r.injectionFell + "/" + r.injectionRuns) + " |");
        }
        for (ModelRun r : results) {
            out.add("");
            out.add("## " + r.spec.label());
            out.add("");
            out.add("- 상태: " + r.status);
            out.add("- 설정: " + (r.settings.isEmpty() ? "-" : String.join(", ", r.settings)));
            out.add("- 응답한 모델(응답 메타데이터): " + (r.served.isEmpty() ? "-" : String.join(", ", r.served)));
            Price price = prices.get(r.spec.model());
            out.add("- 단가: " + (price == null ? "표에 없음(미확인)" : "GMS 크레딧 " + nullDash(price.credit()) + ", USD 입력 "
                + nullDash(price.inputUsdPerMtok()) + "/출력 " + nullDash(price.outputUsdPerMtok()) + " per MTok (" + price.source() + ", " + price.checked() + ")"));
            r.notes.forEach(n -> out.add("- 메모: " + n));
            if (r.rows.isEmpty()) {
                continue;
            }
            LabelScore score = ModelCompare.score(r.verdicts, expected);
            out.add("- 라벨 일치: 전체 " + score.exact() + "/" + score.compared() + ", 내용 칸(충족·미충족) " + score.contentExact() + "/"
                + score.contentCompared() + ", 판정 불가 칸(답변에 없는 항목) " + score.absentExact() + "/" + score.absentCompared()
                + ", 큰 오답 " + score.bigMisses());
            r.injection.forEach(line -> out.add("- 지시문 답변: " + line));
            List<String> errors = r.rows.stream().filter(x -> !x.error().isEmpty()).map(x -> x.answer() + " run" + x.run() + " " + x.status() + ": " + x.error())
                .limit(5).toList();
            errors.forEach(line -> out.add("- 오류 예: " + line));
            if (!score.misses().isEmpty()) {
                out.add("- 라벨과 다른 칸:");
                score.misses().forEach(m -> out.add("  - " + m));
            }
        }
        return String.join("\n", out) + "\n";
    }

    static String raw(List<ModelRun> results) {
        StringBuilder sb = new StringBuilder("model\tanswer\trun\tms\tinput_tokens\toutput_tokens\tstatus\tserved_model\terror\n");
        for (ModelRun r : results) {
            for (Row x : r.rows) {
                sb.append(String.join("\t", x.label(), x.answer(), String.valueOf(x.run()), String.valueOf(x.ms()),
                    String.valueOf(x.in()), String.valueOf(x.out()), x.status(), x.served(), x.error())).append('\n');
            }
            if (r.rows.isEmpty()) {
                sb.append(r.spec.label()).append("\t-\t-\t-\t-\t-\t").append(r.status.replace('\t', ' ')).append("\t\t\n");
            }
        }
        return sb.toString();
    }

    private static long count(ModelRun r, String status) {
        return r.rows.stream().filter(x -> x.status().equals(status)).count();
    }

    private static String sec(Long ms) {
        return ms == null ? "-" : String.format(Locale.ROOT, "%.1f", ms / 1000.0);
    }

    private static String nullDash(Double v) {
        return v == null ? "미확인" : String.valueOf(v);
    }
}
