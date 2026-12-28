package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.common.PlanningId;

import java.util.List;
import java.util.Map;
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
    public static final TowerOption EMPTY = new TowerOption(EMPTY_ID, null, null, OptionMetrics.NONE, List.of(), Map.of(),
            Map.of());

    private final String id;
    private final BuildableCell cell;
    private final TowerType type;
    private final OptionMetrics metrics;
    private final List<RouteSample> coveredRouteSamples;
    private final Map<Integer, Integer> waveEffectivenessPpm;
    private final Map<String, Integer> pairSynergyPpm;

    private TowerOption(String id, BuildableCell cell, TowerType type, OptionMetrics metrics,
                        List<RouteSample> coveredRouteSamples, Map<Integer, Integer> waveEffectivenessPpm,
                        Map<String, Integer> pairSynergyPpm) {
        this.waveEffectivenessPpm = Map.copyOf(waveEffectivenessPpm);
        this.pairSynergyPpm = Map.copyOf(pairSynergyPpm);
        this.id = id;
        this.cell = cell;
        this.type = type;
        this.metrics = metrics;
        this.coveredRouteSamples = List.copyOf(coveredRouteSamples);
    }

    /**
     * @param metrics precomputed single-tower values (see {@link lv.towerdefense.evaluation.OptionEvaluator})
     */
    public static TowerOption of(BuildableCell cell, TowerType type, OptionMetrics metrics) {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(metrics, "metrics");
        return of(cell, type, metrics, List.of());
    }

    /**
     * @param coveredRouteSamples the covered path cells per route (S2): one element per (covered cell, route through
     *                            it); empty if S2 is not tracked (hand-made test options)
     */
    public static TowerOption of(BuildableCell cell, TowerType type, OptionMetrics metrics,
                                 List<RouteSample> coveredRouteSamples) {
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(metrics, "metrics");
        Objects.requireNonNull(coveredRouteSamples, "coveredRouteSamples");
        return new TowerOption(cell.id() + "/" + type.id(), cell, type, metrics, coveredRouteSamples, Map.of(), Map.of());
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

    /** Legacy v1 S7: cost efficiency relative to the scenario's best option (0..1000); {@code 0} for {@link #EMPTY}. */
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
            case LEGACY_COST_EFFICIENCY -> getCostEfficiency();
            case S4_WAVE_25 -> getWaveEffectivenessPpm(25);
            case S5_WAVE_50 -> getWaveEffectivenessPpm(50);
            default -> throw new IllegalArgumentException(c + " has no precomputed single-tower value"
                    + (c.isImplemented() ? "" : " (not implemented yet, step " + c.plannedStep() + ")"));
        };
    }

    /** Indices into the map's path cells covered by this tower (S6); empty for {@link #EMPTY}. */
    public List<Integer> getCoveredSamples() {
        return metrics.coveredSamples();
    }

    /**
     * Same option with its independent-wave effectiveness (B3, {@code lv.towerdefense.evaluation.WaveTable}): wave
     * number → {@code E_w({this})} in ppm. The id stays the same.
     */
    public TowerOption withWaveEffectiveness(Map<Integer, Integer> ppmByWave) {
        if (isEmpty()) {
            throw new IllegalStateException("EMPTY has no wave effectiveness");
        }
        return new TowerOption(id, cell, type, metrics, coveredRouteSamples, ppmByWave, pairSynergyPpm);
    }

    /** {@code E_w({this})} in ppm for a precomputed wave; 0 if not precomputed (or EMPTY). */
    public int getWaveEffectivenessPpm(int wave) {
        return waveEffectivenessPpm.getOrDefault(wave, 0);
    }

    /** Precomputed waves → effectiveness (ppm); empty for EMPTY and hand-made options. */
    public Map<Integer, Integer> getWaveEffectiveness() {
        return waveEffectivenessPpm;
    }

    /**
     * Same option with its S8 pair values (B8b, {@code lv.towerdefense.evaluation.PairTable}): partner option id →
     * {@code s8(this, partner)} in ppm; a partner missing from the map counts as 0 (not a candidate pair). The id
     * stays the same.
     */
    public TowerOption withPairSynergy(Map<String, Integer> s8ByPartner) {
        if (isEmpty()) {
            throw new IllegalStateException("EMPTY has no pair synergy");
        }
        return new TowerOption(id, cell, type, metrics, coveredRouteSamples, waveEffectivenessPpm, s8ByPartner);
    }

    /** S8 value of the pair (this, other) in ppm, may be negative; 0 for EMPTY, the same cell or a non-candidate pair. */
    public int pairSynergyPpm(TowerOption other) {
        return pairSynergyPpm.getOrDefault(other.id, 0);
    }

    /** Partner id → S8 pair value (ppm); empty without a pair table. */
    public Map<String, Integer> getPairSynergy() {
        return pairSynergyPpm;
    }

    /** Covered path cells per route (S2): one element per (covered cell, route through it); empty for {@link #EMPTY}. */
    public List<RouteSample> getCoveredRouteSamples() {
        return coveredRouteSamples;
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
