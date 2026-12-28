package lv.towerdefense.scenario;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerKind;
import lv.towerdefense.domain.TowerStats;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.domain.WaveRules;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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

    private static Scenario withMap(GameMap map) {
        return new Scenario("t", "test", map, TYPES, 100, 2);
    }

    private static Route route(String id, int... xy) {
        List<Position> cells = new ArrayList<>();
        for (int k = 0; k < xy.length; k += 2) {
            cells.add(new Position(xy[k], xy[k + 1]));
        }
        return new Route(id, cells);
    }

    // --- multiple routes and obstacles (R2) ---

    @Test
    void mergingRoutesWithTheSameBaseAreValid() {
        // a: along row 1; b: from (2,2) up into (2,1), then shares (3,1) = base
        var map = GameMap.derive(4, 3, List.of(), List.of(route("a", 0, 1, 1, 1, 2, 1, 3, 1),
                route("b", 2, 2, 2, 1, 3, 1)));
        assertThat(ScenarioValidator.findErrors(withMap(map))).isEmpty();
        assertThat(map.pathCells()).hasSize(5);
    }

    @Test
    void routesWithDifferentEndsAreRejected() {
        var map = GameMap.derive(4, 3, List.of(), List.of(route("a", 0, 1, 1, 1, 2, 1, 3, 1),
                route("b", 3, 2, 2, 2)));
        assertThat(ScenarioValidator.findErrors(withMap(map))).anyMatch(e -> e.contains("single base"));
    }

    @Test
    void duplicateAndBlankRouteIdsAreRejected() {
        var map = GameMap.derive(4, 3, List.of(), List.of(route("a", 0, 1, 1, 1), route("a", 1, 0, 1, 1),
                route(" ", 2, 1, 1, 1)));
        assertThat(ScenarioValidator.findErrors(withMap(map)))
                .anyMatch(e -> e.contains("duplicate route id 'a'"))
                .anyMatch(e -> e.contains("blank id"));
    }

    @Test
    void mapWithoutRoutesIsRejected() {
        var map = new GameMap(4, 3, List.of(), List.of(), CELLS);
        assertThat(ScenarioValidator.findErrors(withMap(map))).anyMatch(e -> e.contains("at least one route"));
    }

    @Test
    void obstacleOnRouteOutsideOrDuplicateIsRejected() {
        var obstacles = List.of(new Position(1, 1), new Position(9, 9), new Position(0, 0), new Position(0, 0));
        var map = new GameMap(4, 3, obstacles, List.of(new Route("r1", ROUTE)), CELLS);
        assertThat(ScenarioValidator.findErrors(withMap(map)))
                .anyMatch(e -> e.contains("lies on an enemy route"))
                .anyMatch(e -> e.contains("outside the map"))
                .anyMatch(e -> e.contains("duplicate obstacle"));
    }

    @Test
    void buildableCellOnObstacleIsRejectedAndDerivationSkipsObstacles() {
        var obstacles = List.of(new Position(1, 0));
        var bad = new GameMap(4, 3, obstacles, List.of(new Route("r1", ROUTE)), CELLS);
        assertThat(ScenarioValidator.findErrors(withMap(bad))).anyMatch(e -> e.contains("is an obstacle"));
        var derived = GameMap.derive(4, 3, obstacles, List.of(new Route("r1", ROUTE)));
        assertThat(derived.buildableCells()).hasSize(12 - 4 - 1)
                .noneMatch(c -> c.position().equals(new Position(1, 0)));
        assertThat(ScenarioValidator.findErrors(withMap(derived))).isEmpty();
    }

    // --- tower stats, targeting, rules catalog, route assignment (R2) ---

    @Test
    void catalogScenarioIsValid() {
        GameRules rules = ScenarioLoader.loadRules("r1-0.1");
        var s = new Scenario("t", "t", GameMap.derive(4, 3, List.of(), List.of(new Route("r1", ROUTE))),
                rules.towerTypes(), 100, 2, rules.defaultTargeting(), rules, RouteAssignment.ROUND_ROBIN);
        assertThat(ScenarioValidator.findErrors(s)).isEmpty();
    }

    @Test
    void towerStatsMustFitTheKind() {
        var cannon = new TowerType("c", "C", 100, 3.0,
                new TowerStats(TowerKind.CANNON, 30, 1.5, 5.0, null, 0.4, 1.5, null, null, null, null));
        var ice = new TowerType("i", "I", 70, 2.0,
                new TowerStats(TowerKind.ICE, -1, 0, null, null, null, null, null, null, 1.0, 2.0));
        var s = new Scenario("t", "t", new GameMap(4, 3, ROUTE, CELLS), List.of(cannon, ice), 100, 2);
        assertThat(ScenarioValidator.findErrors(s))
                .anyMatch(e -> e.contains("splashRadius must be > 0"))
                .anyMatch(e -> e.contains("splashFalloff must be in [0, 1]"))
                .anyMatch(e -> e.contains("ICE damage must be >= 0"))
                .anyMatch(e -> e.contains("cooldown must be > 0"))
                .anyMatch(e -> e.contains("slowFraction must be in (0, 1)"));
    }

    @Test
    void rulesNeedStatsForEveryTowerAndSaneEnemies() {
        GameRules good = ScenarioLoader.loadRules("r1-0.1");
        var badEnemy = new EnemyType("x", "X", 10, 1, 1.0, 0, 3);
        var rules = new GameRules("t", 100, 0.05, good.towerTypes(), List.of(badEnemy),
                new WaveRules(50, 6, 2, 0.06, 1.2, 0.015, 0.4,
                        List.of(new WaveRules.EnemyWeight("ghost", 1)), 2.0), Map.of());
        var s = new Scenario("t", "t", new GameMap(4, 3, ROUTE, CELLS), TYPES, 100, 2, Map.of(), rules,
                RouteAssignment.ROUND_ROBIN);
        assertThat(ScenarioValidator.findErrors(s))
                .anyMatch(e -> e.contains("tower type 'a' has no stats"))
                .anyMatch(e -> e.contains("physicalArmor must be in [0, 1)"))
                .anyMatch(e -> e.contains("leakDamage must be >= 1"))
                .anyMatch(e -> e.contains("no enemy type appears in wave 1"))
                .anyMatch(e -> e.contains("unknown enemy type 'ghost'"))
                .anyMatch(e -> e.contains("no enemy type available in wave 1"));
    }

    @Test
    void targetingKeysMustBeTowerTypesOfTheScenario() {
        var s = new Scenario("t", "t", new GameMap(4, 3, ROUTE, CELLS), TYPES, 100, 2,
                Map.of("laser", TargetPriority.FIRST), null, RouteAssignment.ROUND_ROBIN);
        assertThat(ScenarioValidator.findErrors(s)).anyMatch(e -> e.contains("targeting: unknown tower type 'laser'"));
    }

    @Test
    void routeSharesMustNameExistingRoutes() {
        var shares = new RouteAssignment(RouteAssignment.Mode.SHARES, Map.of("r1", 1, "nope", 0));
        var s = new Scenario("t", "t", new GameMap(4, 3, ROUTE, CELLS), TYPES, 100, 2, Map.of(), null, shares);
        assertThat(ScenarioValidator.findErrors(s))
                .anyMatch(e -> e.contains("unknown route 'nope'"))
                .anyMatch(e -> e.contains("share of 'nope' must be >= 1"));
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
                .anyMatch(e -> e.contains("route 'r1' must contain"));
    }

    @Test
    void buildableCellOnRouteIsRejected() {
        var cells = List.of(new BuildableCell("c1", 1, 1));
        assertThat(ScenarioValidator.findErrors(scenario(ROUTE, cells, TYPES, 100, 2)))
                .anyMatch(e -> e.contains("lies on an enemy route"));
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
