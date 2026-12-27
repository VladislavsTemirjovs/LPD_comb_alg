package lv.towerdefense.domain;

/** Attack mechanics of a tower type (decision 1); the numbers live in the rules catalog. */
public enum TowerKind {
    /** Single target, homing projectile, physical damage. */
    ARCHER,
    /** Homing projectile, area damage with distance falloff, physical damage. */
    CANNON,
    /** Instant magic damage that ignores physical armor, part of it chains to the nearest other enemy. */
    MAGIC,
    /** Instant single-target slow for a fixed duration; slows do not stack (the strongest active one applies). */
    ICE
}
