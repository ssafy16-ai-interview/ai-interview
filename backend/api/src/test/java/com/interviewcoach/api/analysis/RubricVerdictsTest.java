package com.interviewcoach.api.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** 종합 점수 재료(C-47): LLM 판정은 저장 전에 알려진 항목·판정값인지, 항목마다 한 번인지 다시 본다. DB 없이 돈다. */
class RubricVerdictsTest {
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void keepsKnownKeysAndVerdictsInOrder() {
        var verdicts = StoredAnalysisResultHandler.rubricVerdicts(json.readTree("""
            [{"key":"OWN_ACTION","verdict":"MET","source_span_ids":[]},
             {"key":"RESULT","verdict":"UNDETERMINED","source_span_ids":[]},
             {"key":"STRUCTURE","verdict":"PARTIAL","source_span_ids":[]}]
            """));
        assertThat(verdicts).containsExactly(
            java.util.Map.entry("OWN_ACTION", "MET"), java.util.Map.entry("RESULT", "UNDETERMINED"),
            java.util.Map.entry("STRUCTURE", "PARTIAL"));
    }

    @Test
    void dropsTheWholeRubricWhenAnyEntryIsOffContract() {
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("""
            [{"key":"OWN_ACTION","verdict":"MET"},{"key":"CHARISMA","verdict":"MET"}]
            """))).isNull();
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("""
            [{"key":"OWN_ACTION","verdict":"EXCELLENT"}]
            """))).isNull();
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("""
            [{"key":"OWN_ACTION","verdict":"MET"},{"key":"OWN_ACTION","verdict":"UNMET"}]
            """))).isNull();
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("""
            [{"key":"OWN_ACTION"},{"verdict":"MET"},{"key":3,"verdict":"MET"}]
            """))).isNull();
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("[]"))).isNull();
        assertThat(StoredAnalysisResultHandler.rubricVerdicts(json.readTree("{}").path("rubric"))).isNull();
    }
}
