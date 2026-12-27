package lv.towerdefense.domain;

/**
 * Soft criteria S1–S8 of the v2 model ({@code docs/EVALUATION_MODEL.md}). A criterion that is not implemented yet
 * cannot get a weight (it would silently score 0); {@link #plannedStep()} names the step that adds it.
 */
public enum Criterion {
    /** S1: per tower, the number of unique path cells within attack range, summed over towers. */
    S1_COVERAGE(true, true, null),
    /** S2: coverage share of the weakest-covered route, {@code min_r |P_r ∩ ∪C(t)| / |P_r|}. */
    S2_WEAKEST_ROUTE(false, false, "B1"),
    /** S3: attack angle relative to the enemy movement direction (head-on is best). */
    S3_ANGLE(true, true, null),
    /** S4: single-tower effectiveness against wave 25 (battle simulator). */
    S4_WAVE_25(false, true, "B3"),
    /** S5: single-tower effectiveness against wave 50 (battle simulator). */
    S5_WAVE_50(false, true, "B3"),
    /** S6: number of distinct path cells covered by at least one tower (overlap adds nothing). */
    S6_UNIQUE_COVERAGE(true, false, null),
    /** S7 (v1 form until B5 replaces it with savings): relative cost efficiency per tower. */
    S7_COST_EFFICIENCY(true, true, null),
    /** S8: sparse pairwise synergy from same-wave pair simulations. */
    S8_SYNERGY(false, false, "B8b");

    private final boolean implemented;
    private final boolean perTower;
    private final String plannedStep;

    Criterion(boolean implemented, boolean perTower, String plannedStep) {
        this.implemented = implemented;
        this.perTower = perTower;
        this.plannedStep = plannedStep;
    }

    public boolean isImplemented() {
        return implemented;
    }

    /** True if the layout value is a plain sum of precomputed single-tower values. */
    public boolean isPerTower() {
        return perTower;
    }

    /** Roadmap step that implements this criterion, or {@code null} if it is implemented. */
    public String plannedStep() {
        return plannedStep;
    }
}
