package lv.towerdefense.domain;

import java.util.List;
import java.util.Map;

/**
 * Versioned rules catalog ({@code rules/<version>.json}): tower and enemy types, wave generator, base HP, simulator
 * tick and default targeting. Shared by all scenarios that name this version, so benchmarks use one set of rules.
 *
 * @param defaultTargeting priority per tower type id, used where a scenario does not override it
 */
public record GameRules(String version, int baseHp, double tickSeconds, List<TowerType> towerTypes,
                        List<EnemyType> enemyTypes, WaveRules waves, Map<String, TargetPriority> defaultTargeting) {
}
