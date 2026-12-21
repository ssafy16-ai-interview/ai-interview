package com.interviewcoach.api.vision;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * REPORT 조립: 언어 부분 보고서(PARTIAL)와 비언어 관측이 둘 다 끝난 라운드에 READY 판을 새로 게시한다.
 * 보고서는 고칠 수 없으므로(tr_report_immutable) 언어 카드·꼬리질문 후보를 새 판으로 옮기고 비언어 카드를 붙인다.
 * 어느 쪽이 먼저 끝나도 되도록 0.5초마다 대기 라운드를 확인한다.
 * <p>
 * 말이 없어 언어 평가를 건너뛰었거나 언어 평가가 실패한 라운드는 기다릴 언어 결과가 없으므로,
 * 비언어 관측이 끝나면 비언어 카드만으로 READY 판을 게시한다(assembleWithoutLanguage).
 */
@Component
class NonverbalReports {
    private static final Logger log = LoggerFactory.getLogger(NonverbalReports.class);

    private final NonverbalReportMapper store;
    private final TransactionTemplate tx;
    private final JsonMapper json;

    NonverbalReports(NonverbalReportMapper store, TransactionTemplate tx, JsonMapper json) {
        this.store = store;
        this.tx = tx;
        this.json = json;
    }

    @Scheduled(fixedDelay = 500)
    void assemblePending() {
        for (String round : store.pending()) {
            try {
                tx.executeWithoutResult(status -> assemble(round));
            } catch (RuntimeException e) {
                log.error("비언어 보고서 조립 실패 round={}", round, e);
            }
        }
        for (String round : store.pendingWithoutLanguage()) {
            try {
                tx.executeWithoutResult(status -> assembleWithoutLanguage(round));
            } catch (RuntimeException e) {
                log.error("언어 결과 없는 비언어 보고서 조립 실패 round={}", round, e);
            }
        }
    }

    void assembleWithoutLanguage(String round) {
        var target = store.lockSpeechless(round);
        if (target == null || target.transcriptId() == null) return;
        boolean silent = "SKIPPED".equals(target.language());
        String summary = silent
            ? "답변에서 말소리를 찾지 못해 언어 피드백은 만들지 않았어요. 비언어 관측 결과만 보여 드려요."
            : "언어 분석을 완료하지 못해 언어 피드백은 없어요. 비언어 관측 결과만 보여 드려요.";
        var snapshot = json.createObjectNode()
            .put("observation_revision", target.revision()).put("nonverbal_rules", "nonverbal-v1")
            .put("language", target.language());
        String reportId = UUID.randomUUID().toString();
        store.insertNonverbalOnly(reportId, round, target.transcriptId(), target.revision(), summary,
            silent ? "LANGUAGE_SKIPPED_NO_SPEECH" : "LANGUAGE_UNAVAILABLE", json.writeValueAsString(snapshot));
        int priority = 0;
        for (var card : NonverbalCards.from(store.stats(round, target.revision()))) {
            store.insertCard(UUID.randomUUID().toString(), reportId, card.category(), card.observation(),
                card.explanation(), card.suggestion(), ++priority, card.metricKey());
        }
        store.markReady(round);
        log.info("언어 결과 없이 READY 보고서 게시 round={} language={}", round, target.language());
    }

    void assemble(String round) {
        var partial = store.lockPartial(round);
        if (partial == null) return;
        String readyId = UUID.randomUUID().toString();
        var snapshot = (ObjectNode) json.readTree(partial.snapshot());
        var oldSources = snapshot.path("verbal_source_span_ids");
        var newSources = json.createObjectNode();
        Map<String, String> renamed = new HashMap<>();
        for (var card : store.cards(partial.id())) renamed.put(card.id(), UUID.randomUUID().toString());
        renamed.forEach((from, to) -> {
            if (oldSources.has(from)) newSources.set(to, oldSources.get(from));
        });
        snapshot.set("verbal_source_span_ids", newSources);
        snapshot.put("observation_revision", partial.revision()).put("nonverbal_rules", "nonverbal-v1");
        store.insertReady(readyId, partial.id(), json.writeValueAsString(snapshot));

        int priority = 0;
        for (var card : store.cards(partial.id())) {
            store.insertCard(renamed.get(card.id()), readyId, card.category(), card.observation(), card.explanation(),
                card.suggestion(), ++priority, card.metricKey());
        }
        for (var card : NonverbalCards.from(store.stats(round, partial.revision()))) {
            store.insertCard(UUID.randomUUID().toString(), readyId, card.category(), card.observation(),
                card.explanation(), card.suggestion(), ++priority, card.metricKey());
        }
        for (var candidate : store.candidates(partial.id())) {
            String id = UUID.randomUUID().toString();
            store.insertCandidate(id, readyId, candidate.text(), candidate.rationale());
            store.copySources(candidate.id(), id);
        }
        store.markReady(round);
        log.info("READY 보고서 게시 round={} version={}", round, partial.version() + 1);
    }
}
