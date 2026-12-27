package lv.towerdefense.domain;

import java.util.List;

/**
 * One fixed, ordered enemy route from its entry cell to the base. Consecutive cells are orthogonally adjacent. Several
 * routes may cross or merge (share cells); all routes end in the same base cell.
 */
public record Route(String id, List<Position> cells) {

    public Position base() {
        return cells.getLast();
    }
}
