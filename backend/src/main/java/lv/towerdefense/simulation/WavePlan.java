package lv.towerdefense.simulation;

import java.util.List;
import java.util.Map;

/**
 * Deterministic script of wave {@code number}: who spawns when and on which route.
 *
 * @param composition enemy count per enemy type id, in composition order
 */
public record WavePlan(int number, double interval, double hpMultiplier, Map<String, Integer> composition,
                       List<SpawnPlan> spawns) {

    /** Sum of the leak damage of every enemy: the damage the base takes if no enemy is killed. */
    public int potentialLeakDamage() {
        return spawns.stream().mapToInt(s -> s.type().leakDamage()).sum();
    }
}
