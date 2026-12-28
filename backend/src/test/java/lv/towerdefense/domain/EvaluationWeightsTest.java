package lv.towerdefense.domain;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EvaluationWeightsTest {

    @Test
    void onlySetsOneCriterionToOneAndOthersToZero() {
        var w = EvaluationWeights.only(Criterion.S3_ANGLE);
        assertThat(w.weight(Criterion.S3_ANGLE)).isEqualTo(1);
        assertThat(w.weight(Criterion.S1_COVERAGE)).isZero();
    }

    @Test
    void missingCriteriaDefaultToZero() {
        var w = EvaluationWeights.of(Map.of(Criterion.S1_COVERAGE, 5));
        assertThat(w.asMap()).containsEntry(Criterion.S1_COVERAGE, 5).containsEntry(Criterion.S3_ANGLE, 0);
    }

    @Test
    void negativeOrAllZeroWeightsAreRejected() {
        assertThatThrownBy(() -> EvaluationWeights.of(Map.of(Criterion.S1_COVERAGE, -1)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> EvaluationWeights.of(Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rawModeMultipliesByTheWeight() {
        var w = EvaluationWeights.of(java.util.Map.of(Criterion.S1_COVERAGE, 3));
        org.assertj.core.api.Assertions.assertThat(w.points(Criterion.S1_COVERAGE, 7)).isEqualTo(21);
        org.assertj.core.api.Assertions.assertThat(w.mode()).isEqualTo(EvaluationWeights.Mode.RAW);
    }

    @Test
    void normalisedModeNeedsBoundsAndScalesByThem() {
        var w = EvaluationWeights.normalized(java.util.Map.of(Criterion.S1_COVERAGE, 1, Criterion.S3_ANGLE, 3));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> w.points(Criterion.S1_COVERAGE, 1))
                .isInstanceOf(IllegalStateException.class);
        var bounds = new ScoreBounds(java.util.Map.of(Criterion.S1_COVERAGE, 50L, Criterion.S3_ANGLE, 10_000L));
        var b = w.withBounds(bounds);
        // S1: 1e6 * 1/4 * 40/50 = 200 000; S3: 1e6 * 3/4 * 10 000/10 000 = 750 000
        org.assertj.core.api.Assertions.assertThat(b.points(Criterion.S1_COVERAGE, 40)).isEqualTo(200_000);
        org.assertj.core.api.Assertions.assertThat(b.points(Criterion.S3_ANGLE, 10_000)).isEqualTo(750_000);
        // a zero bound contributes nothing instead of dividing by zero
        var zero = EvaluationWeights.normalized(java.util.Map.of(Criterion.S1_COVERAGE, 1, Criterion.LEGACY_COST_EFFICIENCY, 1))
                .withBounds(new ScoreBounds(java.util.Map.of(Criterion.S1_COVERAGE, 50L)));
        org.assertj.core.api.Assertions.assertThat(zero.points(Criterion.LEGACY_COST_EFFICIENCY, 5)).isZero();
    }

    @Test
    void unknownPresetIsRejected() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> EvaluationWeights.preset("NOPE"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("EQUAL_IMPLEMENTED");
    }

    @Test
    void criteriaThatAreNotImplementedYetCannotCarryWeight() {
        for (Criterion c : Criterion.values()) {
            if (!c.isImplemented()) {
                assertThatThrownBy(() -> EvaluationWeights.only(c))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessageContaining("not implemented").hasMessageContaining(c.plannedStep());
            }
        }
        assertThat(Criterion.S2_WEAKEST_ROUTE.isImplemented()).isTrue();   // B1
        assertThat(Criterion.S4_WAVE_25.isImplemented()).isTrue();   // B3
        assertThat(Criterion.S8_SYNERGY.isImplemented()).isTrue();   // B8b
        assertThat(Criterion.S8_SYNERGY.plannedStep()).isNull();
    }

    @Test
    void equalImplementedPresetWeighsExactlyTheImplementedCriteria() {
        var w = EvaluationWeights.preset("EQUAL_IMPLEMENTED");
        assertThat(w.mode()).isEqualTo(EvaluationWeights.Mode.NORMALIZED);
        assertThat(w.asMap()).containsEntry(Criterion.S1_COVERAGE, 1).containsEntry(Criterion.S3_ANGLE, 1)
                .containsEntry(Criterion.S6_UNIQUE_COVERAGE, 1).containsEntry(Criterion.S7_SAVINGS, 1)
                .containsEntry(Criterion.LEGACY_COST_EFFICIENCY, 0)
                .containsEntry(Criterion.S2_WEAKEST_ROUTE, 1).containsEntry(Criterion.S4_WAVE_25, 1)
                .containsEntry(Criterion.S5_WAVE_50, 1).containsEntry(Criterion.S8_SYNERGY, 1);
        // frozen S1–S7 profile (EQUAL_IMPLEMENTED as of B5)
        var s17 = EvaluationWeights.preset("EQUAL_S1_S7");
        assertThat(s17.totalWeight()).isEqualTo(7);
        assertThat(s17.asMap()).containsEntry(Criterion.S8_SYNERGY, 0).containsEntry(Criterion.LEGACY_COST_EFFICIENCY, 0)
                .containsEntry(Criterion.S7_SAVINGS, 1).containsEntry(Criterion.S2_WEAKEST_ROUTE, 1);
    }

    @Test
    void equalR2PresetIsFrozenAtTheFourCriteriaOfR2() {
        var w = EvaluationWeights.preset("EQUAL_R2");
        assertThat(w.mode()).isEqualTo(EvaluationWeights.Mode.NORMALIZED);
        assertThat(w.asMap()).containsEntry(Criterion.S1_COVERAGE, 1).containsEntry(Criterion.S3_ANGLE, 1)
                .containsEntry(Criterion.S6_UNIQUE_COVERAGE, 1).containsEntry(Criterion.LEGACY_COST_EFFICIENCY, 1)
                .containsEntry(Criterion.S2_WEAKEST_ROUTE, 0).containsEntry(Criterion.S7_SAVINGS, 0);
        assertThat(w.totalWeight()).isEqualTo(4);
        assertThat(Criterion.LEGACY_COST_EFFICIENCY.isLegacy()).isTrue();
        assertThat(Criterion.S7_SAVINGS.isLegacy()).isFalse();
    }
}
