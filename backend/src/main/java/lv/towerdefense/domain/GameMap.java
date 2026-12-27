package lv.towerdefense.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Static 2D grid map.
 *
 * @param obstacles      cells where nothing can be built and no route passes
 * @param routes         one or more ordered enemy routes; they may cross or merge and all end in the same base cell
 * @param buildableCells cells where towers may be placed. Scenario files never list them: {@link #derive} makes every
 *                       cell that is neither on a route nor an obstacle buildable (decision 9). Code (tests) may pass
 *                       an explicit list, which the validator still checks.
 */
public record GameMap(int width, int height, List<Position> obstacles, List<Route> routes,
                      List<BuildableCell> buildableCells) {

    public GameMap {
        obstacles = obstacles == null ? List.of() : List.copyOf(obstacles);
        routes = routes == null ? List.of() : List.copyOf(routes);
        buildableCells = buildableCells == null ? List.of() : List.copyOf(buildableCells);
    }

    /** Single-route map with an explicit buildable-cell list and no obstacles (used by unit tests). */
    public GameMap(int width, int height, List<Position> route, List<BuildableCell> buildableCells) {
        this(width, height, List.of(), List.of(new Route("r1", route)), buildableCells);
    }

    /**
     * Map whose buildable cells are all cells that are neither on a route nor an obstacle, in row-major order
     * (y, then x), with ids {@code "c<x>-<y>"}.
     */
    public static GameMap derive(int width, int height, List<Position> obstacles, List<Route> routes) {
        Set<Position> blocked = new HashSet<>(obstacles == null ? List.of() : obstacles);
        if (routes != null) {
            for (Route r : routes) {
                if (r != null && r.cells() != null) {
                    blocked.addAll(r.cells());
                }
            }
        }
        List<BuildableCell> cells = new ArrayList<>();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                if (!blocked.contains(new Position(x, y))) {
                    cells.add(new BuildableCell(cellId(x, y), x, y));
                }
            }
        }
        return new GameMap(width, height, obstacles, routes, cells);
    }

    public static String cellId(int x, int y) {
        return "c" + x + "-" + y;
    }

    /**
     * The unique path cells P of all routes (the spatial union), in order of first appearance: route by route, cell by
     * cell. A cell shared by several routes appears once. These are the samples of S1 and S6.
     */
    public List<Position> pathCells() {
        Set<Position> unique = new LinkedHashSet<>();
        for (Route r : routes) {
            unique.addAll(r.cells());
        }
        return List.copyOf(unique);
    }
}
