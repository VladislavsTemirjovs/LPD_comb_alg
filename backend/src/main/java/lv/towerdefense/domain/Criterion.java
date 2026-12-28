package lv.towerdefense.domain;

/**
 * Soft criteria S1–S8 of the v2 model ({@code docs/EVALUATION_MODEL.md}). A criterion that is not implemented yet
 * cannot get a weight (it would silently score 0); {@link #plannedStep()} names the step that adds it.
 */
public enum Criterion {
    /** S1: per tower, the number of unique path cells within attack range, summed over towers. */
    S1_COVERAGE(true, true, null),
    /**
     * S2: coverage share of the weakest-covered route, {@code min_r |P_r ∩ ∪C(t)| / |P_r|}, in parts per million
     * ({@link RouteSamples#ppm}); a layout value (union of the towers' coverage per route).
     */
    S2_WEAKEST_ROUTE(true, false, null),
    /** S3: attack angle relative to the enemy movement direction (head-on is best). */
    S3_ANGLE(true, true, null),
    /** S4: single-tower effectiveness {@code E_25({t})} in ppm, from the precomputed wave table (B3). */
    S4_WAVE_25(true, true, null),
    /** S5: single-tower effectiveness {@code E_50({t})} in ppm, from the precomputed wave table (B3). */
    S5_WAVE_50(true, true, null),
    /** S6: number of distinct path cells covered by at least one tower (overlap adds nothing). */
    S6_UNIQUE_COVERAGE(true, false, null),
    /**
     * S7: savings share {@code (budget − spent) / budget} in ppm (B5); a small bonus for spending less (decision 47).
     * A layout value; 0 when the budget is 0.
     */
    S7_SAVINGS(true, false, null),
    /**
     * S8: pairwise synergy (B8b), {@code Σ_{i<j} s8(i,j)} over active towers, {@code s8 = Σ_w β_w I_w(i,j)} in ppm from
     * the precomputed pair table ({@code PairTable}); negative pairs lower the score; pairs outside the table count 0.
     */
    S8_SYNERGY(true, false, null),
    /**
     * Legacy v1 S7, NOT part of the S1–S8 model: per tower {@code round(1000 · e / e_best)}, e = coverage / price.
     * Kept, clearly named, only so the frozen preset EQUAL_R2 and the R2–B1 reference results stay reproducible
     * (same rule as for the old S2, EVALUATION_MODEL §3). Not in EQUAL_IMPLEMENTED or any S1–S8 profile.
     */
    LEGACY_COST_EFFICIENCY(true, true, null);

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

    /** True for a criterion outside the S1–S8 model, kept only for reproducing older results. */
    public boolean isLegacy() {
        return this == LEGACY_COST_EFFICIENCY;
    }

    /** Roadmap step that implements this criterion, or {@code null} if it is implemented. */
    public String plannedStep() {
        return plannedStep;
    }
}
