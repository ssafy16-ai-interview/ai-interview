package com.interviewcoach.worker.feedback;

import com.interviewcoach.worker.feedback.LanguageFeedback.Verdict;
import com.interviewcoach.worker.feedback.RubricAgreement.Cell;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static com.interviewcoach.worker.feedback.LanguageFeedback.Verdict.MET;
import static com.interviewcoach.worker.feedback.LanguageFeedback.Verdict.PARTIAL;
import static com.interviewcoach.worker.feedback.LanguageFeedback.Verdict.UNDETERMINED;
import static com.interviewcoach.worker.feedback.LanguageFeedback.Verdict.UNMET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RubricAgreementTest {

    private static Cell c(String id, RubricKey k) {
        return new Cell(id, k);
    }

    @Test
    void kappaMatchesHandCalculation() {
        // 관측 일치 0.75, 우연 일치 0.5×0.25 + 0.5×0.75 = 0.5 → kappa 0.5
        List<Verdict[]> pairs = List.of(new Verdict[]{MET, MET}, new Verdict[]{MET, UNMET},
            new Verdict[]{UNMET, UNMET}, new Verdict[]{UNMET, UNMET});
        assertThat(RubricAgreement.percentAgreement(pairs)).isEqualTo(0.75);
        assertThat(RubricAgreement.cohenKappa(pairs)).isCloseTo(0.5, within(1e-9));
    }

    @Test
    void kappaUndefinedWhenBothUseOneCategory() {
        assertThat(RubricAgreement.cohenKappa(List.of(new Verdict[]{MET, MET}, new Verdict[]{MET, MET}))).isNull();
        assertThat(RubricAgreement.cohenKappa(List.of())).isNull();
    }

    @Test
    void pairsOnlyCommonCellsOfOneKey() {
        Map<Cell, Verdict> a = Map.of(c("a1", RubricKey.RESULT), MET, c("a1", RubricKey.OWN_ACTION), UNMET,
            c("a2", RubricKey.RESULT), PARTIAL);
        Map<Cell, Verdict> b = Map.of(c("a1", RubricKey.RESULT), PARTIAL, c("a1", RubricKey.OWN_ACTION), UNMET);
        assertThat(RubricAgreement.pairs(a, b, RubricKey.RESULT)).hasSize(1);
        assertThat(RubricAgreement.pairs(a, b, null)).hasSize(2);
    }

    @Test
    void selfConsistencyAndMajorityWithTie() {
        Cell x = c("a1", RubricKey.RESULT);
        Cell y = c("a1", RubricKey.STRUCTURE);
        List<Map<Cell, Verdict>> runs = List.of(Map.of(x, MET, y, PARTIAL), Map.of(x, MET, y, UNMET),
            Map.of(x, MET, y, MET));
        assertThat(RubricAgreement.selfConsistency(runs, null)).isEqualTo(0.5);
        assertThat(RubricAgreement.selfConsistency(runs, RubricKey.RESULT)).isEqualTo(1.0);
        Map<Cell, Verdict> m = RubricAgreement.majority(runs);
        assertThat(m.get(x)).isEqualTo(MET);
        assertThat(m.get(y)).isEqualTo(UNDETERMINED); // 1:1:1 동률은 확정하지 않는다
    }

    @Test
    void consensusKeepsOnlyAgreedCells() {
        Cell x = c("a1", RubricKey.RESULT);
        Cell y = c("a1", RubricKey.STRUCTURE);
        assertThat(RubricAgreement.consensus(Map.of(x, MET, y, PARTIAL), Map.of(x, MET, y, UNMET)))
            .containsExactlyEntriesOf(Map.of(x, MET));
    }
}
