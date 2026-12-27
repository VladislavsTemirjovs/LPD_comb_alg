package lv.towerdefense.domain;

import java.util.List;

/**
 * Deterministic wave generator parameters (Q-R1-3). For wave {@code n = 1..waves}:
 * count {@code countBase + floor(n / countDivisor)}, HP multiplier {@code 1 + hpGrowthPerWave * (n - 1)},
 * spawn interval {@code max(intervalMin, intervalStart - intervalStep * (n - 1))} seconds, composition by
 * {@code composition} weights among the enemy types already unlocked ({@code firstWave <= n}). The generator itself
 * is built in SIM1.
 *
 * @param pauseBetweenWaves seconds after a wave is cleared before the next one starts (full battle)
 */
public record WaveRules(int waves, int countBase, int countDivisor, double hpGrowthPerWave, double intervalStart,
                        double intervalStep, double intervalMin, List<EnemyWeight> composition,
                        double pauseBetweenWaves) {

    /** Relative share of one enemy type in a wave. */
    public record EnemyWeight(String enemyType, int weight) {
    }
}
