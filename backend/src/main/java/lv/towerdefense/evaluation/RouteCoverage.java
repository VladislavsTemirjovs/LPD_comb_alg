package lv.towerdefense.evaluation;

import lv.towerdefense.domain.Position;

import java.util.List;

/**
 * S1 — route coverage, evaluated once per tower option before solving.
 * <p>
 * Sampling policy: every route cell is one sample, located at the cell centre. A sample is covered by a tower
 * when the Euclidean distance between the tower cell centre and the route cell centre is at most the tower range
 * (inclusive). Because both points are cell centres, the distance is {@code sqrt(dx^2 + dy^2)} in cell units.
 */
public final class RouteCoverage {

    /** Tolerance for the inclusive comparison, so a range of exactly e.g. sqrt(5) is not lost to rounding. */
    private static final double EPSILON = 1e-9;

    private RouteCoverage() {
    }

    /** True if the route cell is within {@code range} of the tower cell (inclusive). */
    public static boolean covers(Position tower, double range, Position routeCell) {
        long dx = routeCell.x() - tower.x();
        long dy = routeCell.y() - tower.y();
        return dx * dx + dy * dy <= range * range + EPSILON;
    }

    /** Number of route samples (route cells) covered by a tower at {@code tower} with radius {@code range}. */
    public static int coveredSamples(Position tower, double range, List<Position> route) {
        int count = 0;
        for (Position cell : route) {
            if (covers(tower, range, cell)) {
                count++;
            }
        }
        return count;
    }
}
