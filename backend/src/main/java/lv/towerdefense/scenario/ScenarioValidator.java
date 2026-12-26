package lv.towerdefense.scenario;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerType;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Checks that a scenario is well-formed before any optimization runs.
 * <p>
 * Rules:
 * <ul>
 *   <li>id is non-blank, budget &ge; 0, maxTowers &ge; 1;</li>
 *   <li>map width and height &ge; 1;</li>
 *   <li>route is non-empty, inside the map, has no repeated cell, and consecutive cells are orthogonally adjacent
 *       (continuous route);</li>
 *   <li>at least one buildable cell; buildable cell ids and positions are unique, inside the map and not on the route;</li>
 *   <li>at least one tower type; tower type ids are unique, price &gt; 0, range &gt; 0.</li>
 * </ul>
 */
public final class ScenarioValidator {

    private ScenarioValidator() {
    }

    /** Returns all validation errors; an empty list means the scenario is valid. */
    public static List<String> findErrors(Scenario scenario) {
        List<String> errors = new ArrayList<>();
        if (scenario == null) {
            errors.add("scenario is missing");
            return errors;
        }
        if (isBlank(scenario.id())) {
            errors.add("id must not be blank");
        }
        if (scenario.budget() < 0) {
            errors.add("budget must be >= 0, was " + scenario.budget());
        }
        if (scenario.maxTowers() < 1) {
            errors.add("maxTowers must be >= 1, was " + scenario.maxTowers());
        }
        validateMap(scenario.map(), errors);
        validateTowerTypes(scenario.towerTypes(), errors);
        return errors;
    }

    /** Throws {@link InvalidScenarioException} listing every error, if any. */
    public static void validate(Scenario scenario) {
        List<String> errors = findErrors(scenario);
        if (!errors.isEmpty()) {
            throw new InvalidScenarioException(scenario == null ? "?" : scenario.id(), errors);
        }
    }

    private static void validateMap(GameMap map, List<String> errors) {
        if (map == null) {
            errors.add("map is missing");
            return;
        }
        if (map.width() < 1 || map.height() < 1) {
            errors.add("map size must be at least 1x1, was " + map.width() + "x" + map.height());
            return;
        }
        Set<Position> routeCells = validateRoute(map, errors);
        validateBuildableCells(map, routeCells, errors);
    }

    private static Set<Position> validateRoute(GameMap map, List<String> errors) {
        Set<Position> routeCells = new HashSet<>();
        List<Position> route = map.route();
        if (route == null || route.isEmpty()) {
            errors.add("route must contain at least one cell");
            return routeCells;
        }
        Position previous = null;
        for (int i = 0; i < route.size(); i++) {
            Position p = route.get(i);
            if (p == null) {
                errors.add("route[" + i + "] is missing");
                previous = null;
                continue;
            }
            if (!p.isInside(map.width(), map.height())) {
                errors.add("route[" + i + "] " + p + " is outside the map");
            }
            if (!routeCells.add(p)) {
                errors.add("route[" + i + "] " + p + " repeats an earlier route cell");
            }
            if (previous != null && !previous.isOrthogonallyAdjacentTo(p)) {
                errors.add("route is not continuous between route[" + (i - 1) + "] " + previous
                        + " and route[" + i + "] " + p);
            }
            previous = p;
        }
        return routeCells;
    }

    private static void validateBuildableCells(GameMap map, Set<Position> routeCells, List<String> errors) {
        List<BuildableCell> cells = map.buildableCells();
        if (cells == null || cells.isEmpty()) {
            errors.add("at least one buildable cell is required");
            return;
        }
        Set<String> ids = new HashSet<>();
        Set<Position> positions = new HashSet<>();
        for (BuildableCell cell : cells) {
            if (cell == null) {
                errors.add("buildable cell entry is missing");
                continue;
            }
            if (isBlank(cell.id())) {
                errors.add("buildable cell at " + cell.position() + " has a blank id");
            } else if (!ids.add(cell.id())) {
                errors.add("duplicate buildable cell id '" + cell.id() + "'");
            }
            Position p = cell.position();
            if (!p.isInside(map.width(), map.height())) {
                errors.add("buildable cell '" + cell.id() + "' " + p + " is outside the map");
            }
            if (!positions.add(p)) {
                errors.add("buildable cell '" + cell.id() + "' duplicates position " + p);
            }
            if (routeCells.contains(p)) {
                errors.add("buildable cell '" + cell.id() + "' " + p + " lies on the enemy route");
            }
        }
    }

    private static void validateTowerTypes(List<TowerType> towerTypes, List<String> errors) {
        if (towerTypes == null || towerTypes.isEmpty()) {
            errors.add("at least one tower type is required");
            return;
        }
        Set<String> ids = new HashSet<>();
        for (TowerType type : towerTypes) {
            if (type == null) {
                errors.add("tower type entry is missing");
                continue;
            }
            if (isBlank(type.id())) {
                errors.add("tower type has a blank id");
            } else if (!ids.add(type.id())) {
                errors.add("duplicate tower type id '" + type.id() + "'");
            }
            if (type.price() <= 0) {
                errors.add("tower type '" + type.id() + "' price must be > 0, was " + type.price());
            }
            if (!(type.range() > 0)) {
                errors.add("tower type '" + type.id() + "' range must be > 0, was " + type.range());
            }
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
