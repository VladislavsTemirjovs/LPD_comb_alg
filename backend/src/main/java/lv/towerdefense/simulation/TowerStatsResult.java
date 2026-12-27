package lv.towerdefense.simulation;

/**
 * Per-tower outcome of a run.
 *
 * @param usefulDamage         damage that reduced hit points (overkill excluded), including splash and chain
 * @param kills                enemies whose last hit point this tower removed
 * @param leakDamagePrevented  leak damage of the enemies this tower killed
 * @param slowsApplied         Ice: slows applied or refreshed
 */
public record TowerStatsResult(String towerId, String towerType, int shots, int hits, int kills, double usefulDamage,
                               int leakDamagePrevented, int slowsApplied) {
}
