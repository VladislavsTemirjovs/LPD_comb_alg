package lv.towerdefense.evaluation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CostEfficiencyTest {

    @Test
    void bestOptionGetsFullScale() {
        assertThat(CostEfficiency.relative(7, 50, 7, 50)).isEqualTo(1000);
    }

    @Test
    void equallyEfficientOptionsWithDifferentPricesScoreTheSame() {
        // 14 per 100 = 7 per 50
        assertThat(CostEfficiency.relative(14, 100, 7, 50)).isEqualTo(1000);
    }

    @Test
    void lessEfficientOptionScoresProportionally() {
        // (13/100) / (7/50) = 0.92857 -> 929
        assertThat(CostEfficiency.relative(13, 100, 7, 50)).isEqualTo(929);
        assertThat(CostEfficiency.relative(3, 50, 7, 50)).isEqualTo(429);
    }

    @Test
    void zeroCoverageAndNoCoverageAnywhereGiveZero() {
        assertThat(CostEfficiency.relative(0, 50, 7, 50)).isZero();
        assertThat(CostEfficiency.relative(0, 50, 0, 1)).isZero();
    }

    @Test
    void efficiencyComparisonIsExact() {
        assertThat(CostEfficiency.moreEfficient(7, 50, 13, 100)).isTrue();
        assertThat(CostEfficiency.moreEfficient(14, 100, 7, 50)).isFalse(); // equal, not more
        assertThat(CostEfficiency.moreEfficient(1, 1000, 0, 1)).isTrue();
    }
}
