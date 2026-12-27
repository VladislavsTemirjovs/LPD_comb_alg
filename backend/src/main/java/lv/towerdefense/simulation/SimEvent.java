package lv.towerdefense.simulation;

/**
 * Timestamped simulator event for replay (frontend plays them back, it never re-runs physics). Recorded only when
 * requested.
 *
 * @param enemyId  spawn order number within the run, or -1
 * @param towerId  tower (option id) for SHOT, HIT, SLOW, PROJECTILE_EXPIRED and the killing tower for DEATH, else null
 * @param x        position (cell-centre coordinates) of the enemy (SHOT: of the target), NaN if not applicable
 * @param value    SPAWN: hp; LEAK / BASE_DESTROYED / WAVE_END: base HP after the event; HIT: useful damage;
 *                 SLOW: slow fraction; else 0
 */
public record SimEvent(long tick, double time, Type type, int wave, int enemyId, String enemyType, String routeId,
                       String towerId, double x, double y, double value) {

    public enum Type { WAVE_START, SPAWN, LEAK, SHOT, HIT, SLOW, DEATH, PROJECTILE_EXPIRED, WAVE_END, BASE_DESTROYED }
}
