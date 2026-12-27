package lv.towerdefense.evaluation;

import lv.towerdefense.domain.Position;

import java.util.List;

/**
 * S3 — attack angle, evaluated once per tower option before solving (interpretation PROPOSED, see
 * {@code docs/R1_RULES_PROPOSAL.md} §7).
 * <ul>
 *   <li>Firing direction at a sample: vector from the tower centre to the path cell centre (never zero, towers are
 *       never on a route).</li>
 *   <li>Movement direction (route tangent) at index {@code i} of a route: {@code route[i+1] - route[i-1]} (central
 *       difference); one-sided at the first/last cell. At a 90-degree corner it is diagonal, the average of the
 *       incoming and outgoing direction. A one-cell route has no direction; its sample counts as neutral (0.5).</li>
 *   <li>With {@code theta} the angle between firing and movement direction, a route contributes
 *       {@code (1 - cos theta) / 2}: 1 head-on (enemy moves straight at the tower), 0.5 sideways, 0 moving away.</li>
 *   <li>A path cell shared by several routes takes the average over those routes, so it counts once like in S1.</li>
 * </ul>
 * Per option {@code S3 = round(1000 * sum over covered path cells)}.
 */
public final class AngleScore {

    public static final int SCALE = 1000;

    private AngleScore() {
    }

    public static int compute(Position tower, double range, PathSamples samples) {
        double sum = 0;
        List<Position> cells = samples.cells();
        for (int i = 0; i < cells.size(); i++) {
            if (RouteCoverage.covers(tower, range, cells.get(i))) {
                sum += cellValue(tower, samples.occurrences(i));
            }
        }
        return (int) Math.round(SCALE * sum);
    }

    /** Average of {@link #sampleValue} over the routes through one path cell. */
    static double cellValue(Position tower, List<PathSamples.Occurrence> occurrences) {
        double total = 0;
        for (PathSamples.Occurrence o : occurrences) {
            total += sampleValue(tower, o.routeCells(), o.index());
        }
        return total / occurrences.size();
    }

    /** Value in [0, 1] of index {@code i} of one route for a tower at {@code tower}. */
    static double sampleValue(Position tower, List<Position> route, int i) {
        Position cell = route.get(i);
        double vx = cell.x() - tower.x();
        double vy = cell.y() - tower.y();
        Position before = route.get(Math.max(0, i - 1));
        Position after = route.get(Math.min(route.size() - 1, i + 1));
        double tx = after.x() - before.x();
        double ty = after.y() - before.y();
        double vLen = Math.hypot(vx, vy);
        double tLen = Math.hypot(tx, ty);
        if (vLen == 0 || tLen == 0) {
            return 0.5;
        }
        double cos = (vx * tx + vy * ty) / (vLen * tLen);
        cos = Math.max(-1.0, Math.min(1.0, cos));
        return (1.0 - cos) / 2.0;
    }
}
