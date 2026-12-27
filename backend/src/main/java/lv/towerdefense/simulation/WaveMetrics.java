package lv.towerdefense.simulation;

/**
 * Outcome of one independent wave (fresh state, runs to the end even below 0 base HP) for a tower layout, with the
 * normalised outcomes of EVALUATION_MODEL §4.
 *
 * @param enemies             enemies spawned
 * @param totalSpawnedHp      sum of the spawned enemies' max HP
 * @param potentialLeakDamage base damage without towers ({@code baseDamageNoTowers_w}: in an independent wave every
 *                            enemy leaks when nothing shoots)
 * @param baseDamage          base damage with the layout (may exceed the base HP)
 * @param usefulDamage        HP removed by towers, overkill excluded
 * @param ticks               duration of the wave in ticks (start to last resolved enemy, inclusive)
 */
public record WaveMetrics(int wave, int enemies, double totalSpawnedHp, int potentialLeakDamage, int baseDamage,
                          int leaked, int killed, double usefulDamage, long ticks) {

    /** {@code preventedDamage_w = (baseDamageNoTowers_w − baseDamage_w) / max(1, baseDamageNoTowers_w)} ∈ [0, 1]. */
    public double preventedFraction() {
        return (potentialLeakDamage - baseDamage) / (double) Math.max(1, potentialLeakDamage);
    }

    /** {@code usefulDamage_w = usefulDamage / max(1, totalSpawnedHp)} ∈ [0, 1]. */
    public double usefulFraction() {
        return usefulDamage / Math.max(1.0, totalSpawnedHp);
    }
}
