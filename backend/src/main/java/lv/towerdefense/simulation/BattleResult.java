package lv.towerdefense.simulation;

import java.util.List;

/**
 * Outcome of a simulation run.
 *
 * @param mode              INDEPENDENT_WAVE (fresh state, continues below 0 HP) or FULL_BATTLE (waves 1..50, stops
 *                          at 0 HP)
 * @param wavesCompleted    waves finished while the base was alive (independent mode: 1)
 * @param baseHpRemaining   {@code baseHp − baseDamageTaken}; may be negative in independent mode, never below 0 in
 *                          a full battle
 * @param usefulDamageDealt   damage that reduced hit points (overkill excluded), all towers
 * @param leakDamagePrevented leak damage of all killed enemies (what the base would have taken from them)
 * @param towers              per-tower statistics, in tower order (option id)
 * @param events              empty unless events were requested
 */
public record BattleResult(Mode mode, int wavesCompleted, int baseHp, int baseHpRemaining, int baseDamageTaken,
                           int enemiesSpawned, int enemiesLeaked, int enemiesKilled, double usefulDamageDealt,
                           int leakDamagePrevented, boolean survived, long ticks, List<WaveResult> waves,
                           List<TowerStatsResult> towers, List<SimEvent> events) {

    public enum Mode { INDEPENDENT_WAVE, FULL_BATTLE }

    /** The same result with an empty event list (for summaries next to a separately stored event log). */
    public BattleResult withoutEvents() {
        return events.isEmpty() ? this : new BattleResult(mode, wavesCompleted, baseHp, baseHpRemaining,
                baseDamageTaken, enemiesSpawned, enemiesLeaked, enemiesKilled, usefulDamageDealt, leakDamagePrevented,
                survived, ticks, waves, towers, List.of());
    }
}
