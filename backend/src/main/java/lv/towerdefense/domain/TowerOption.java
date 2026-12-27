package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.common.PlanningId;

import java.util.List;
import java.util.Objects;

/**
 * One possible value of a tower slot: either a (buildable cell, tower type) pair or the shared {@link #EMPTY} value
 * meaning "nothing is built in this slot".
 * <p>
 * Options are only ever created for buildable cells, so a tower can never be placed on an illegal cell.
 * <p>
 * Each option also carries its precomputed single-tower evaluation values (the interim report's
 * {@code EvaluationMatrix}), so score rules read them in O(1) instead of recomputing geometry on every move.
 */
public final class TowerOption {

    public static final String EMPTY_ID = "EMPTY";

    /** Shared sentinel: no tower. Costs nothing, occupies no cell. Many slots may use it at the same time. */
    public static final TowerOption EMPTY = new TowerOption(EMPTY_ID, null, null, OptionMetrics.NONE);

    private final String id;
    private final BuildableCell cell;
    private final TowerType type;
    private final OptionMetrics metrics;

    private TowerOption(String id, BuildableCell cell, TowerType type, OptionMetrics metrics) {
        this.id = id;
        this.cell = cell;
        this.type = type;
        this.metrics = metrics;
    }

    /**
     * @param metrics precomputed single-tower values (see {@link lv.towerdefense.evaluation.OptionEvaluator})
     */
    public static TowerOption of(BuildableCell cell, TowerType type, OptionMetrics metrics) {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(metrics, "metrics");
        return new TowerOption(cell.id() + "/" + type.id(), cell, type, metrics);
    }

    /** Stable identifier: {@code "EMPTY"} or {@code "<cellId>/<towerTypeId>"}. */
    @PlanningId
    public String getId() {
        return id;
    }

    /** The cell, or {@code null} for {@link #EMPTY}. */
    public BuildableCell getCell() {
        return cell;
    }

    /** The tower type, or {@code null} for {@link #EMPTY}. */
    public TowerType getType() {
        return type;
    }

    public boolean isEmpty() {
        return cell == null;
    }

    /** Price of this option; {@code 0} for {@link #EMPTY}. */
    public int getPrice() {
        return isEmpty() ? 0 : type.price();
    }

    public OptionMetrics getMetrics() {
        return metrics;
    }

    /** S1: number of unique path cells covered by this tower; {@code 0} for {@link #EMPTY}. */
    public int getRouteCoverage() {
        return metrics.routeCoverage();
    }

    /** S3: attack angle quality (0..1000 per covered sample); {@code 0} for {@link #EMPTY}. */
    public int getAngleScore() {
        return metrics.angleScore();
    }

    /** S7: cost efficiency relative to the scenario's best option (0..1000); {@code 0} for {@link #EMPTY}. */
    public int getCostEfficiency() {
        return metrics.costEfficiency();
    }

    /**
     * Raw single-tower value of a per-tower criterion; 0 for {@link #EMPTY}.
     *
     * @throws IllegalArgumentException for a criterion without a per-tower value (S6 is a layout value, see
     *                                  {@link #getCoveredSamples}) or one that is not implemented yet
     */
    public int rawValue(Criterion c) {
        return switch (c) {
            case S1_COVERAGE -> getRouteCoverage();
            case S3_ANGLE -> getAngleScore();
            case S7_COST_EFFICIENCY -> getCostEfficiency();
            default -> throw new IllegalArgumentException(c + " has no precomputed single-tower value"
                    + (c.isImplemented() ? "" : " (not implemented yet, step " + c.plannedStep() + ")"));
        };
    }

    /** Indices into the map's path cells covered by this tower (S6); empty for {@link #EMPTY}. */
    public List<Integer> getCoveredSamples() {
        return metrics.coveredSamples();
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof TowerOption other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return id;
    }
}
