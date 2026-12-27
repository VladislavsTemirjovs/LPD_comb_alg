package lv.towerdefense.domain;

import java.util.List;

/**
 * Single-tower evaluation values of one {@link TowerOption}, computed once before solving.
 *
 * @param routeCoverage  S1: number of unique path cells within range
 * @param angleScore     S3: {@code round(1000 * sum over covered path cells of the route-averaged (1 - cos theta)/2)}
 * @param costEfficiency S7: {@code round(1000 * e / e_best)}, e = routeCoverage / price, relative to the scenario's
 *                       most efficient option (see {@code CostEfficiency}); 0 until set with {@link #withCostEfficiency}
 * @param coveredSamples indices into {@link GameMap#pathCells()} of the covered path cells, ascending; used by S6.
 *                       Either empty (not tracked, e.g. hand-made test metrics) or exactly {@code routeCoverage} long.
 */
public record OptionMetrics(int routeCoverage, int angleScore, int costEfficiency, List<Integer> coveredSamples) {

    public static final OptionMetrics NONE = new OptionMetrics(0, 0);

    /** Metrics without covered-sample indices and without S7. */
    public OptionMetrics(int routeCoverage, int angleScore) {
        this(routeCoverage, angleScore, 0, List.of());
    }

    /** Metrics with covered-sample indices; S7 not yet set. */
    public OptionMetrics(int routeCoverage, int angleScore, List<Integer> coveredSamples) {
        this(routeCoverage, angleScore, 0, coveredSamples);
    }

    public OptionMetrics withCostEfficiency(int value) {
        return new OptionMetrics(routeCoverage, angleScore, value, coveredSamples);
    }

    public OptionMetrics {
        if (routeCoverage < 0 || angleScore < 0 || costEfficiency < 0) {
            throw new IllegalArgumentException("metrics must be >= 0");
        }
        coveredSamples = List.copyOf(coveredSamples);
        if (!coveredSamples.isEmpty() && coveredSamples.size() != routeCoverage) {
            throw new IllegalArgumentException("coveredSamples size " + coveredSamples.size()
                    + " != routeCoverage " + routeCoverage);
        }
    }
}
