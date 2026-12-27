package lv.towerdefense.simulation;

/**
 * Outcome of one wave.
 *
 * @param completed  false only for the wave in which the full battle stopped because the base was destroyed
 * @param startTick  first tick of the wave (its tick-0 spawn)
 * @param endTick    tick in which the last enemy was resolved (or the base was destroyed)
 */
public record WaveResult(int wave, int spawned, int leaked, int killed, int baseDamage, long startTick, long endTick,
                         boolean completed) {
}
