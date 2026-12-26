package lv.towerdefense.domain;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TowerOptionTest {

    private static final BuildableCell CELL = new BuildableCell("c1", 2, 3);
    private static final TowerType ARROW = new TowerType("arrow", "Arrow", 50, 2.0);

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
        TowerOption option = TowerOption.of(CELL, ARROW, 5);
        assertThat(option.isEmpty()).isFalse();
        assertThat(option.getId()).isEqualTo("c1/arrow");
        assertThat(option.getPrice()).isEqualTo(50);
        assertThat(option.getRouteCoverage()).isEqualTo(5);
        assertThat(option).isEqualTo(TowerOption.of(CELL, ARROW, 5));
    }

    @Test
    void negativeCoverageIsRejected() {
        assertThatThrownBy(() -> TowerOption.of(CELL, ARROW, -1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void defensePlanTotalsIgnoreEmptyAndUnassignedSlots() {
        var plan = new DefensePlan("t", null, List.of(ARROW), 100, 3,
                List.of(TowerOption.EMPTY, TowerOption.of(CELL, ARROW, 0)), List.of(
                new TowerPlacement("slot-0", TowerOption.of(CELL, ARROW, 0)),
                new TowerPlacement("slot-1", TowerOption.EMPTY),
                new TowerPlacement("slot-2")));
        assertThat(plan.getTotalPrice()).isEqualTo(50);
        assertThat(plan.getActiveTowerCount()).isEqualTo(1);
    }
}
