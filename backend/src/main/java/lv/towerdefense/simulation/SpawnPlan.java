package lv.towerdefense.simulation;

import lv.towerdefense.domain.EnemyType;

/**
 * One scripted enemy of a wave.
 *
 * @param index     position in the wave's spawn order (0-based)
 * @param maxHp     hit points at spawn: {@code baseHp × hpMultiplier} of the wave
 * @param routeId   route assigned before the simulation (no pathfinding)
 * @param spawnTime seconds after the wave start: {@code index × interval}
 */
public record SpawnPlan(int index, EnemyType type, double maxHp, String routeId, double spawnTime) {
}
