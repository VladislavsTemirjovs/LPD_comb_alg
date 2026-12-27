package lv.towerdefense.evaluation;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class RouteCoverageTest {

    private static final Position ORIGIN = new Position(0, 0);

    @Test
    void distanceExactlyEqualToRangeIsCovered() {
        assertThat(RouteCoverage.covers(ORIGIN, 2.0, new Position(2, 0))).isTrue();
        assertThat(RouteCoverage.covers(ORIGIN, 2.0, new Position(0, 2))).isTrue();
    }

    @Test
    void justBeyondRangeIsNotCovered() {
        // sqrt(5) ~ 2.236 > 2
        assertThat(RouteCoverage.covers(ORIGIN, 2.0, new Position(2, 1))).isFalse();
    }

    @Test
    void irrationalRangeIsInclusiveDespiteRounding() {
        assertThat(RouteCoverage.covers(ORIGIN, Math.sqrt(5), new Position(2, 1))).isTrue();
        assertThat(RouteCoverage.covers(ORIGIN, Math.sqrt(2), new Position(1, 1))).isTrue();
    }

    @Test
    void diagonalNeighbourNeedsRangeOfAtLeastSqrt2() {
        assertThat(RouteCoverage.covers(ORIGIN, 1.0, new Position(1, 1))).isFalse();
        assertThat(RouteCoverage.covers(ORIGIN, 1.5, new Position(1, 1))).isTrue();
    }

    @Test
    void cornerTowerOnMapEdgeCountsOnlyCellsInRange() {
        // tower in the corner (0,0), route along row 1: (0,1) d=1, (1,1) d=sqrt2, (2,1) d=sqrt5, (3,1) d=sqrt10
        var route = List.of(new Position(0, 1), new Position(1, 1), new Position(2, 1), new Position(3, 1));
        assertThat(RouteCoverage.coveredSamples(ORIGIN, 2.0, route)).isEqualTo(2);
        assertThat(RouteCoverage.coveredSamples(ORIGIN, 3.0, route)).isEqualTo(3);
        assertThat(RouteCoverage.coveredSamples(ORIGIN, 0.5, route)).isZero();
    }

    @Test
    void largerRangeNeverCoversFewerSamples() {
        var route = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json").map().pathCells();
        Position tower = new Position(3, 3);
        int previous = -1;
        for (double range = 0.5; range <= 8.0; range += 0.25) {
            int covered = RouteCoverage.coveredSamples(tower, range, route);
            assertThat(covered).as("range %.2f", range).isGreaterThanOrEqualTo(previous);
            previous = covered;
        }
        assertThat(previous).isEqualTo(route.size());
    }

    @Test
    void xsFixtureCoverageMatchesHandComputedValues() {
        DefensePlan plan = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"));
        Map<String, Integer> coverage = plan.getTowerOptions().stream()
                .collect(Collectors.toMap(TowerOption::getId, TowerOption::getRouteCoverage));
        Map<String, TowerOption> byId = plan.getTowerOptions().stream()
                .collect(Collectors.toMap(TowerOption::getId, Function.identity()));

        // c1-0 = (1,0): ice r=2 covers (0,1),(1,1),(2,1); archer r=2.5 also (3,1)
        assertThat(coverage.get("c1-0/ice")).isEqualTo(3);
        assertThat(coverage.get("c1-0/archer")).isEqualTo(4);
        assertThat(coverage.get("c1-0/magic")).isEqualTo(4);
        // values cross-checked with an independent script
        assertThat(coverage.get("c2-5/ice")).isEqualTo(7);
        assertThat(coverage.get("c2-5/archer")).isEqualTo(9);
        assertThat(coverage.get("c3-3/cannon")).isEqualTo(13);
        assertThat(coverage.get("c4-2/cannon")).isEqualTo(12);
        assertThat(coverage.get("EMPTY")).isZero();
        assertThat(byId.values()).allMatch(o -> o.getRouteCoverage() >= 0);
    }
}
