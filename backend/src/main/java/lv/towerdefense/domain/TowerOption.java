package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.common.PlanningId;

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
    public static final TowerOption EMPTY = new TowerOption(EMPTY_ID, null, null, 0);

    private final String id;
    private final BuildableCell cell;
    private final TowerType type;
    private final int routeCoverage;

    private TowerOption(String id, BuildableCell cell, TowerType type, int routeCoverage) {
        this.id = id;
        this.cell = cell;
        this.type = type;
        this.routeCoverage = routeCoverage;
    }

    /**
     * @param routeCoverage S1 value: number of route samples this tower covers (see
     *                      {@link lv.towerdefense.evaluation.RouteCoverage})
     */
    public static TowerOption of(BuildableCell cell, TowerType type, int routeCoverage) {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(type, "type");
        if (routeCoverage < 0) {
            throw new IllegalArgumentException("routeCoverage must be >= 0, was " + routeCoverage);
        }
        return new TowerOption(cell.id() + "/" + type.id(), cell, type, routeCoverage);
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

    /** S1: number of route samples covered by this tower; {@code 0} for {@link #EMPTY}. */
    public int getRouteCoverage() {
        return routeCoverage;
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
