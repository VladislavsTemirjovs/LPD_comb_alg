package lv.towerdefense.evaluation;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AngleScoreTest {

    // straight route moving right along y = 0
    private static final List<Position> EASTWARD = List.of(
            new Position(0, 0), new Position(1, 0), new Position(2, 0), new Position(3, 0), new Position(4, 0));

    @Test
    void enemyComingStraightAtTheTowerIsBest() {
        // tower ahead of the route end, on the same line: enemy at (3,0) moves towards (5,0)
        assertThat(AngleScore.sampleValue(new Position(5, 0), EASTWARD, 3)).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void enemyMovingStraightAwayIsWorst() {
        // tower behind the route start
        assertThat(AngleScore.sampleValue(new Position(-1, 0), EASTWARD, 1)).isCloseTo(0.0, within(1e-12));
    }

    @Test
    void enemyCrossingSidewaysIsNeutral() {
        // tower directly above sample (2,0): firing straight down, enemy moves right
        assertThat(AngleScore.sampleValue(new Position(2, 1), EASTWARD, 2)).isCloseTo(0.5, within(1e-12));
    }

    @Test
    void endpointsUseOneSidedDirection() {
        // first sample (0,0): direction (1,0)-(0,0) = east; tower above -> sideways
        assertThat(AngleScore.sampleValue(new Position(0, 1), EASTWARD, 0)).isCloseTo(0.5, within(1e-12));
        assertThat(AngleScore.sampleValue(new Position(4, 1), EASTWARD, 4)).isCloseTo(0.5, within(1e-12));
    }

    @Test
    void cornerUsesTheDiagonalBetweenIncomingAndOutgoingDirection() {
        // route goes east then turns south at (1,0): (0,0) -> (1,0) -> (1,1); tangent at the corner = (1,1)
        var corner = List.of(new Position(0, 0), new Position(1, 0), new Position(1, 1));
        // tower at (2,-1): firing direction to the corner is (-1,1) -> perpendicular to (1,1) -> 0.5
        assertThat(AngleScore.sampleValue(new Position(2, -1), corner, 1)).isCloseTo(0.5, within(1e-12));
        // tower at (2,1): firing direction (-1,-1) -> opposite to (1,1) -> enemy approaching -> 1
        assertThat(AngleScore.sampleValue(new Position(2, 1), corner, 1)).isCloseTo(1.0, within(1e-12));
    }

    @Test
    void oneCellRouteIsNeutral() {
        assertThat(AngleScore.sampleValue(new Position(1, 0), List.of(new Position(0, 0)), 0)).isEqualTo(0.5);
    }

    @Test
    void pathCellSharedByTwoRoutesTakesTheAverageAndCountsOnce() {
        // route a goes east along y = 0 into (2,0); route b comes from the south (2,2) -> (2,1) -> (2,0)
        var a = new lv.towerdefense.domain.Route("a", List.of(new Position(0, 0), new Position(1, 0), new Position(2, 0)));
        var b = new lv.towerdefense.domain.Route("b", List.of(new Position(2, 2), new Position(2, 1), new Position(2, 0)));
        var map = new lv.towerdefense.domain.GameMap(4, 4, List.of(), List.of(a, b), List.of());
        PathSamples samples = PathSamples.of(map);
        assertThat(samples.cells()).hasSize(5); // (2,0) appears once
        Position tower = new Position(3, 0);
        // only (2,0) in range 1.0: route a moves east towards the tower (1.0), route b moves north, sideways (0.5)
        assertThat(AngleScore.compute(tower, 1.0, samples)).isEqualTo(750);
    }

    @Test
    void xsFixtureValuesMatchIndependentScript() {
        DefensePlan plan = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"));
        Map<String, Integer> s3 = plan.getTowerOptions().stream()
                .collect(Collectors.toMap(TowerOption::getId, TowerOption::getAngleScore));
        // values from an independent Python script (scratch xs_v2.py), rules r1-0.1
        assertThat(s3.get("c1-0/ice")).isEqualTo(1500);
        assertThat(s3.get("c1-0/archer")).isEqualTo(1553);
        assertThat(s3.get("c3-3/cannon")).isEqualTo(6119);
        assertThat(s3.get("c2-5/ice")).isEqualTo(3500);
        assertThat(s3.get("c2-5/archer")).isEqualTo(4500);
        assertThat(s3.get("c4-2/cannon")).isEqualTo(5712);
        assertThat(s3.get("EMPTY")).isZero();
    }

    @Test
    void aRouteThatRevisitsACellAveragesOverItsVisits() {
        // the route passes (1,0) eastwards, turns via (1,1)... and comes back to (1,0) westwards
        var r = new lv.towerdefense.domain.Route("loop", List.of(new Position(0, 0), new Position(1, 0),
                new Position(2, 0), new Position(2, 1), new Position(1, 1), new Position(1, 0), new Position(0, 0)));
        var map = new lv.towerdefense.domain.GameMap(4, 4, List.of(), List.of(r), List.of());
        PathSamples samples = PathSamples.of(map);
        int i = samples.cells().indexOf(new Position(1, 0));
        assertThat(samples.occurrences(i)).hasSize(2);
        Position tower = new Position(1, -1);   // north of (1,0): both visits pass sideways
        double v = AngleScore.cellValue(tower, samples.occurrences(i));
        assertThat(v).isCloseTo((AngleScore.sampleValue(tower, r.cells(), 1) + AngleScore.sampleValue(tower, r.cells(), 5)) / 2,
                within(1e-12));
        assertThat(v).isBetween(0.0, 1.0);
    }

    @Test
    void everyOptionIsBoundedByItsCoverageAndDeterministic() {
        for (String res : List.of("/scenarios/test-two-routes.json", "/scenarios/xs-8x8-r1-0.1.json")) {
            var scenario = ScenarioLoader.load(getClass().getResourceAsStream(res));
            DefensePlan a = DefensePlanFactory.fromScenario(scenario);
            DefensePlan b = DefensePlanFactory.fromScenario(scenario);
            for (int k = 0; k < a.getTowerOptions().size(); k++) {
                TowerOption o = a.getTowerOptions().get(k);
                assertThat(o.getAngleScore()).as(o.getId()).isBetween(0, AngleScore.SCALE * o.getRouteCoverage());
                assertThat(b.getTowerOptions().get(k).getAngleScore()).as(o.getId()).isEqualTo(o.getAngleScore());
            }
        }
    }
}
