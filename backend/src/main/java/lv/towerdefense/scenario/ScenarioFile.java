package lv.towerdefense.scenario;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.TargetPriority;

import java.util.List;
import java.util.Map;

/**
 * JSON form of a scenario (schema version 2). Tower and enemy stats, waves and default targeting are not in the
 * file: {@code rules} names a versioned catalog {@code rules/<rules>.json} on the classpath.
 *
 * @param schemaVersion     must be 2
 * @param rules             rules catalog version, e.g. {@code "r1-0.1"}
 * @param allowedTowerTypes optional subset of the catalog's tower type ids, in the order to use; null = all
 * @param targeting         optional per-tower-type overrides of the catalog's default targeting
 * @param routeAssignment   optional; null = round robin
 */
public record ScenarioFile(Integer schemaVersion, String id, String name, String rules, int budget, int maxTowers,
                           List<String> allowedTowerTypes, Map<String, TargetPriority> targeting, MapFile map,
                           RouteAssignment routeAssignment) {

    /**
     * Map geometry. Buildable cells are always derived (all cells that are neither on a route nor an obstacle),
     * so {@code buildableCells} may only be absent or null.
     */
    public record MapFile(int width, int height, List<Position> obstacles, List<Route> routes,
                          Object buildableCells) {
    }
}
