package com.interviewcoach.worker.messaging;

import com.interviewcoach.worker.feedback.LanguageFeedback;
import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.interviewcoach.worker.feedback.RubricKey;
import com.interviewcoach.worker.feedback.SpeechMetrics;
import com.interviewcoach.worker.feedback.TranscriptSpan;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisJob;
import com.interviewcoach.worker.messaging.AnalysisMessages.AnalysisResult;
import com.networknt.schema.InputFormat;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaLocation;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 직렬화한 메시지가 저장소 루트 contracts/events 의 JSON 스키마를 지키는지 본다(STRUCTURE.md 6절). */
class AnalysisMessagesTest {

    private static final Path EVENTS = Path.of("..", "..", "contracts", "events"); // 작업 폴더 = backend/ai-worker
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String S1 = "00000000-0000-4000-8000-000000000001";
    private static final String S2 = "00000000-0000-4000-8000-000000000002";

    private static Schema schema(String file) throws Exception {
        // 계약의 $id 가 상대 경로라 파일 위치를 기준 주소로 준다
        Path p = EVENTS.resolve(file).toAbsolutePath().normalize();
        return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
            .getSchema(SchemaLocation.of(p.toUri().toString()), Files.readString(p), InputFormat.JSON);
    }

    private static List<String> errors(Schema schema, Object message) {
        JsonNode node = JSON.valueToTree(message);
        return schema.validate(node).stream().map(Object::toString).toList();
    }

    private static AnalysisJob job() {
        return JSON.readValue("""
            {"schema_version":1,"event_id":"00000000-0000-4000-8000-0000000000e1",
             "job_id":"00000000-0000-4000-8000-0000000000a1","round_id":"00000000-0000-4000-8000-0000000000b1",
             "stage":"LLM_EVALUATE","input_revision":2,"attempt":1,"lease_token":7,
             "payload_ref":{"transcript_revision_id":"00000000-0000-4000-8000-0000000000c1",
               "question_text":"갈등을 해결한 경험","question_category":"EXPERIENCE","rubric_version":"experience-v1"}}
            """, AnalysisJob.class);
    }

    private static LanguageFeedback feedback() {
        var spans = List.of(new TranscriptSpan(S1, 0, 4_000, "저는 일정 충돌을 직접 조율했습니다"),
            new TranscriptSpan(S2, 8_000, 12_000, "음 결과는 잘 기억나지 않습니다"));
        return new LanguageFeedback("experience-v1", "feedback-v2", "gpt-4.1-mini",
            List.of(new LanguageFeedback.RubricResult(RubricKey.OWN_ACTION, Verdict.MET, List.of(S1), "직접 행동"),
                new LanguageFeedback.RubricResult(RubricKey.RESULT, Verdict.UNMET, List.of(S2), "결과 없음")),
            "행동은 분명하고 결과가 빠졌다", List.of("본인 행동을 구체적으로 말함"),
            List.of(new LanguageFeedback.Card(1, "결과가 없다", "결과가 있어야 기여를 판단한다", "수치로 결과를 말한다",
                List.of(spans.get(1)))),
            new LanguageFeedback.Followup(RubricKey.RESULT, "그 조율로 무엇이 달라졌나요?", "결과가 빠짐"),
            SpeechMetrics.of(spans));
    }

    @Test
    void jobFromApiMatchesContract() throws Exception {
        assertThat(errors(schema("analysis-job.schema.json"), job())).isEmpty();
    }

    @Test
    void succeededResultMatchesContractAndEchoesLease() throws Exception {
        AnalysisResult r = AnalysisMessages.succeeded(job(), feedback());
        assertThat(errors(schema("analysis-result.schema.json"), r)).isEmpty();
        assertThat(r.leaseToken()).isEqualTo(7);
        assertThat(r.inputRevision()).isEqualTo(2);
        assertThat(r.result().followupCandidates()).singleElement()
            .satisfies(c -> assertThat(c.sourceSpanIds()).containsExactly(S2)); // 꼬리질문 근거 = 대상 항목 근거
        assertThat(r.result().items()).singleElement().satisfies(i -> assertThat(i.sourceSpanIds()).containsExactly(S2));
        assertThat(r.result().speechMetrics().longSilencesMs()).hasSize(1);
    }

    @Test
    void failedResultMatchesContract() throws Exception {
        AnalysisResult r = AnalysisMessages.failed(job(), "LLM_TIMEOUT", true);
        assertThat(errors(schema("analysis-result.schema.json"), r)).isEmpty();
        assertThat(JSON.writeValueAsString(r)).doesNotContain("\"result\"").doesNotContain("\"model\"");
    }

    @Test
    void contractRejectsSucceededWithoutResult() throws Exception {
        AnalysisResult ok = AnalysisMessages.succeeded(job(), feedback());
        Map<String, Object> broken = JSON.convertValue(ok, Map.class);
        broken.remove("result");
        assertThat(errors(schema("analysis-result.schema.json"), broken)).isNotEmpty();
    }

    @Test
    void refusesOtherStages() {
        AnalysisJob vision = new AnalysisJob(1, S1, S1, S1, "VISION_VERIFY", 1, 1, 1, Map.of());
        assertThatThrownBy(() -> AnalysisMessages.succeeded(vision, feedback()))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
