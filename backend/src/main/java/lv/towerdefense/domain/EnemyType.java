package lv.towerdefense.domain;

/**
 * Enemy kind from the rules catalog.
 *
 * @param baseHp        hit points in wave 1 (scaled per wave by the wave rules)
 * @param speed         cells per second
 * @param physicalArmor fraction of physical damage removed, in [0, 1); magic ignores it
 * @param leakDamage    base HP lost when this enemy reaches the base
 * @param firstWave     first wave in which this type appears
 */
public record EnemyType(String id, String name, double baseHp, double speed, double physicalArmor, int leakDamage,
                        int firstWave) {
}
