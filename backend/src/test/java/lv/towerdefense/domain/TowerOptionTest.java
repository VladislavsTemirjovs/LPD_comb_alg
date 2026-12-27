package lv.towerdefense.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TowerOptionTest {

    private static final BuildableCell CELL = new BuildableCell("c1", 2, 3);
    private static final TowerType ARROW = new TowerType("arrow", "Arrow", 50, 2.0);
    private static final List<Integer> FIVE = List.of(0, 1, 2, 3, 4);

    @Test
    void emptyOptionCostsNothingAndHasNoCell() {
        assertThat(TowerOption.EMPTY.isEmpty()).isTrue();
        assertThat(TowerOption.EMPTY.getPrice()).isZero();
        assertThat(TowerOption.EMPTY.getCell()).isNull();
        assertThat(TowerOption.EMPTY.getId()).isEqualTo("EMPTY");
        assertThat(TowerOption.EMPTY.getRouteCoverage()).isZero();
    }

    @Test
    void realOptionHasStableIdAndPrice() {
        TowerOption option = TowerOption.of(CELL, ARROW, new OptionMetrics(5, 777, FIVE).withCostEfficiency(300));
        assertThat(option.isEmpty()).isFalse();
        assertThat(option.getId()).isEqualTo("c1/arrow");
        assertThat(option.getPrice()).isEqualTo(50);
        assertThat(option.getRouteCoverage()).isEqualTo(5);
        assertThat(option.getAngleScore()).isEqualTo(777);
        assertThat(option.getCostEfficiency()).isEqualTo(300);
        assertThat(option.rawValue(Criterion.S1_COVERAGE)).isEqualTo(5);
        assertThat(option.rawValue(Criterion.S3_ANGLE)).isEqualTo(777);
        assertThat(option.rawValue(Criterion.S7_COST_EFFICIENCY)).isEqualTo(300);
        assertThat(option).isEqualTo(TowerOption.of(CELL, ARROW, new OptionMetrics(5, 777, FIVE)));
    }

    @Test
    void coveredSamplesMustMatchRouteCoverage() {
        assertThat(new OptionMetrics(2, 0, List.of(3, 4)).coveredSamples()).containsExactly(3, 4);
        assertThatThrownBy(() -> new OptionMetrics(3, 0, List.of(3, 4)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(TowerOption.EMPTY.getCoveredSamples()).isEmpty();
    }

    @Test
    void negativeCoverageIsRejected() {
        assertThatThrownBy(() -> new OptionMetrics(-1, 0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OptionMetrics(0, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OptionMetrics(0, 0).withCostEfficiency(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void criteriaThatAreNotImplementedHaveNoOptionValue() {
        TowerOption option = TowerOption.of(CELL, ARROW, new OptionMetrics(5, 777, FIVE));
        assertThatThrownBy(() -> option.rawValue(Criterion.S4_WAVE_25))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("B3");
        assertThatThrownBy(() -> option.rawValue(Criterion.S6_UNIQUE_COVERAGE))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void defensePlanTotalsIgnoreEmptyAndUnassignedSlots() {
        var plan = new DefensePlan("t", null, List.of(ARROW), 100, 3, EvaluationWeights.only(Criterion.S1_COVERAGE),
                List.of(TowerOption.EMPTY, TowerOption.of(CELL, ARROW, OptionMetrics.NONE)), List.of(
                new TowerPlacement("slot-0", TowerOption.of(CELL, ARROW, OptionMetrics.NONE)),
                new TowerPlacement("slot-1", TowerOption.EMPTY),
                new TowerPlacement("slot-2")));
        assertThat(plan.getTotalPrice()).isEqualTo(50);
        assertThat(plan.getActiveTowerCount()).isEqualTo(1);
    }
}
