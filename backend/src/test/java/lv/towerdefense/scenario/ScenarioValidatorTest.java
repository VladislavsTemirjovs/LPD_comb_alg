package lv.towerdefense.scenario;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerType;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScenarioValidatorTest {

    // 4x3 map, straight route along row 1, buildable cells above and below it
    private static final List<Position> ROUTE = List.of(
            new Position(0, 1), new Position(1, 1), new Position(2, 1), new Position(3, 1));
    private static final List<BuildableCell> CELLS = List.of(
            new BuildableCell("c1", 1, 0), new BuildableCell("c2", 2, 2));
    private static final List<TowerType> TYPES = List.of(new TowerType("a", "A", 50, 2.0));

    private static Scenario scenario(List<Position> route, List<BuildableCell> cells, List<TowerType> types,
                                     int budget, int maxTowers) {
        return new Scenario("t", "test", new GameMap(4, 3, route, cells), types, budget, maxTowers);
    }

    private static Scenario valid() {
        return scenario(ROUTE, CELLS, TYPES, 100, 2);
    }

    @Test
    void validScenarioHasNoErrors() {
        assertThat(ScenarioValidator.findErrors(valid())).isEmpty();
    }

    @Test
    void zeroBudgetIsAllowed() {
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, CELLS, TYPES, 0, 1))).isEmpty();
    }

    @Test
    void negativeBudgetAndZeroMaxTowersAreRejected() {
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, CELLS, TYPES, -1, 0)))
                .anyMatch(e -> e.contains("budget"))
                .anyMatch(e -> e.contains("maxTowers"));
    }

    @Test
    void routeWithGapIsRejected() {
        var gap = List.of(new Position(0, 1), new Position(2, 1));
        assertThat(ScenarioValidator.findErrors(scenario(gap, CELLS, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("not continuous"));
    }

    @Test
    void diagonalRouteStepIsRejected() {
        var diagonal = List.of(new Position(0, 1), new Position(1, 2));
        assertThat(ScenarioValidator.findErrors(scenario(diagonal, CELLS, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("not continuous"));
    }

    @Test
    void routeRepeatingACellIsRejected() {
        var loop = List.of(new Position(0, 1), new Position(1, 1), new Position(0, 1));
        assertThat(ScenarioValidator.findErrors(scenario(loop, CELLS, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("repeats"));
    }

    @Test
    void routeOutsideMapIsRejected() {
        var outside = List.of(new Position(3, 1), new Position(4, 1));
        assertThat(ScenarioValidator.findErrors(scenario(outside, CELLS, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("outside the map"));
    }

    @Test
    void emptyRouteIsRejected() {
        assertThat(ScenarioValidator.findErrors(scenario(List.of(), CELLS, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("route must contain"));
    }

    @Test
    void buildableCellOnRouteIsRejected() {
        var cells = List.of(new BuildableCell("c1", 1, 1));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, cells, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("lies on the enemy route"));
    }

    @Test
    void buildableCellOnMapEdgeIsAllowedButOutsideIsRejected() {
        var edge = List.of(new BuildableCell("c1", 3, 2));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, edge, TYPES, 100, 2))).isEmpty();

        var outside = List.of(new BuildableCell("c1", 4, 2));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, outside, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("outside the map"));
    }

    @Test
    void duplicateBuildableIdsAndPositionsAreRejected() {
        var cells = List.of(new BuildableCell("c1", 1, 0), new BuildableCell("c1", 1, 0));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, cells, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("duplicate buildable cell id"))
                .anyMatch(e -> e.contains("duplicates position"));
    }

    @Test
    void noBuildableCellsIsRejected() {
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, List.of(), TYPES, 100, 2)))
                .anyMatch(e -> e.contains("buildable cell is required"));
    }

    @Test
    void invalidTowerTypesAreRejected() {
        var types = List.of(new TowerType("a", "A", 0, 2.0), new TowerType("a", "A2", 10, 0.0));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, CELLS, types, 100, 2)))
                .anyMatch(e -> e.contains("price must be > 0"))
                .anyMatch(e -> e.contains("range must be > 0"))
                .anyMatch(e -> e.contains("duplicate tower type id"));
    }

    @Test
    void noTowerTypesIsRejected() {
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, CELLS, List.of(), 100, 2)))
                .anyMatch(e -> e.contains("tower type is required"));
    }

    @Test
    void validateThrowsWithAllErrors() {
        assertThatThrownBy(() -> ScenarioValidator.validate(scenario(List.of(), List.of(), List.of(), -5, 0)))
                .isInstanceOf(InvalidScenarioException.class)
                .satisfies(e -> assertThat(((InvalidScenarioException) e).getErrors()).hasSize(5));
    }
}
