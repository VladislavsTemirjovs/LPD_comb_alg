package lv.towerdefense.domain;

import java.util.List;
import java.util.Map;

/**
 * Complete, resolved problem input: the scenario file with its rules catalog applied (tower types filtered by
 * {@code allowedTowerTypes}, targeting defaults filled in, buildable cells derived).
 *
 * @param towerTypes      tower types that may be built in this scenario
 * @param budget          maximum total price of all built towers
 * @param maxTowers       maximum number of built towers
 * @param targeting       target priority per tower type id (user input, not optimised)
 * @param rules           the rules catalog; {@code null} only for hand-made test scenarios without battle data
 * @param routeAssignment how wave enemies are spread over the routes
 */
public record Scenario(String id, String name, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers,
                       Map<String, TargetPriority> targeting, GameRules rules, RouteAssignment routeAssignment) {

    /** Hand-made scenario without rules catalog (geometry and solver tests). */
    public Scenario(String id, String name, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers) {
        this(id, name, map, towerTypes, budget, maxTowers, Map.of(), null, RouteAssignment.ROUND_ROBIN);
    }
}
