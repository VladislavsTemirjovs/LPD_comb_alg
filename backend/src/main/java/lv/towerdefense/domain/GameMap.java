package lv.towerdefense.domain;

import java.util.List;

/**
 * Static 2D grid map.
 *
 * @param route          ordered enemy route from entry to exit; consecutive cells must be orthogonally adjacent
 * @param buildableCells cells where towers may be placed; no cell may lie on the route
 */
public record GameMap(int width, int height, List<Position> route, List<BuildableCell> buildableCells) {
}
