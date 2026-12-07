package com.interviewcoach.api.analysis;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
class StoredAnalysisResultHandler implements AnalysisResultHandler {
    private final AnalysisResultMapper store;
    private final JsonMapper json;

    StoredAnalysisResultHandler(AnalysisResultMapper store, JsonMapper json) {
        this.store = store;
        this.json = json;
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void handle(EvaluationResult result, String payloadHash) {
        String roundId = result.roundId().toString();
        String jobId = result.jobId().toString();
        String eventId = result.eventId().toString();
        var owner = store.owner(roundId);
        if (owner == null || store.lockUser(owner.userId()) == null || store.lockSession(owner.sessionId()) == null) {
            return;
        }
        var round = store.lockRound(roundId);
        var job = store.lockJob(jobId, roundId);
        if (round == null || job == null) {
            return;
        }
        String existingHash = store.processedHash(eventId);
        if (existingHash != null) {
            if (!existingHash.equals(payloadHash)) {
                throw new IllegalArgumentException("Conflicting analysis event payload");
            }
            return;
        }
        boolean current = ("ANALYZING".equals(round.status()) || "PARTIAL_READY".equals(round.status()))
            && "RUNNING".equals(job.status()) && round.revision() == result.inputRevision()
            && job.revision() == result.inputRevision() && job.attempt() == result.attempt()
            && job.leaseToken() == result.leaseToken();
        store.recordEvent(eventId, jobId, roundId, payloadHash, result.attempt(), result.leaseToken(),
            current ? "APPLIED" : "IGNORED_STALE");
        if (!current) {
            return;
        }
        switch (result.outcome()) {
            case Failure failure -> {
                store.fail(jobId, requiredText(failure.code(), 60), failure.retryable());
                store.markLanguageFailed(roundId);
            }
            case Success success -> {
                String reportId = publishLanguageReport(success, roundId, job.transcriptId(), result.inputRevision());
                store.succeed(jobId, reportId);
                store.markPartial(roundId);
            }
        }
    }

    private String publishLanguageReport(Success success, String roundId, String transcriptId, int revision) {
        if (transcriptId == null || store.finalTranscript(transcriptId, roundId) == null) {
            throw new IllegalArgumentException("Evaluation job has no matching final transcript");
        }
        Set<String> transcriptSpans = new HashSet<>(store.spanIds(transcriptId));
        JsonNode feedback = success.feedback();
        JsonNode strengths = feedback.path("strengths");
        for (JsonNode strength : strengths) {
            requiredText(strength, 4000);
        }
        String reportId = UUID.randomUUID().toString();
        var sourceSnapshot = json.createObjectNode();
        var cardSources = sourceSnapshot.putObject("verbal_source_span_ids");
        var cardIds = new ArrayList<String>();
        for (JsonNode card : feedback.path("items")) {
            if (!"VERBAL".equals(card.path("category").asString())
                || !card.path("source_event_ids").isArray() || !card.path("source_event_ids").isEmpty()) {
                throw new IllegalArgumentException("Unexpected language feedback card");
            }
            String cardId = UUID.randomUUID().toString();
            cardIds.add(cardId);
            var sourceIds = cardSources.putArray(cardId);
            validatedSources(card.path("source_span_ids"), transcriptSpans).stream().sorted().forEach(sourceIds::add);
        }
        store.insertReport(new AnalysisResultMapper.Report(reportId, roundId, transcriptId,
            store.nextReportVersion(roundId), revision, requiredText(feedback.path("summary"), 4000),
            json.writeValueAsString(strengths), json.writeValueAsString(sourceSnapshot),
            requiredText(success.model(), 100), requiredText(success.promptVersion(), 60),
            requiredText(success.rubricVersion(), 60)));
        int priority = 0;
        for (JsonNode card : feedback.path("items")) {
            store.insertCard(cardIds.get(priority), reportId, requiredText(card.path("observation"), 4000),
                requiredText(card.path("explanation"), 4000), requiredText(card.path("suggestion"), 4000), ++priority);
        }
        for (JsonNode candidate : feedback.path("followup_candidates")) {
            Set<String> sources = validatedSources(candidate.path("source_span_ids"), transcriptSpans);
            if (sources.isEmpty()) {
                throw new IllegalArgumentException("Follow-up candidate requires a transcript source");
            }
            String id = UUID.randomUUID().toString();
            store.insertCandidate(id, reportId, requiredText(candidate.path("text"), 2000),
                requiredText(candidate.path("rationale"), 4000));
            sources.forEach(span -> store.insertCandidateSource(id, span));
        }
        return reportId;
    }

    private static Set<String> validatedSources(JsonNode sources, Set<String> transcriptSpans) {
        if (!sources.isArray()) {
            throw new IllegalArgumentException("Missing transcript source list");
        }
        Set<String> valid = new HashSet<>();
        for (JsonNode source : sources) {
            String id = requiredText(source, 36);
            if (!transcriptSpans.contains(id)) {
                throw new IllegalArgumentException("Evidence does not belong to the analyzed transcript");
            }
            valid.add(id);
        }
        return valid;
    }

    private static String requiredText(JsonNode node, int maximum) {
        return requiredText(node.isString() ? node.asString() : null, maximum);
    }

    private static String requiredText(String value, int maximum) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > maximum) {
            throw new IllegalArgumentException("Invalid analysis result text");
        }
        return value;
    }
}
