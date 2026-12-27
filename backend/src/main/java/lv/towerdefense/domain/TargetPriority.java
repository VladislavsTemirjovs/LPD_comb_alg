package lv.towerdefense.domain;

/**
 * Which enemy in range a tower attacks (chosen by the user per tower type, never optimised; Q-R1-4/5). Ties: FIRST,
 * then the smaller enemy id (spawn order).
 */
public enum TargetPriority {
    /** Smallest remaining path distance to the base. */
    FIRST,
    /** Largest remaining path distance to the base. */
    LAST,
    /** Highest current hit points. */
    STRONGEST,
    /** Lowest current hit points. */
    WEAKEST
}
