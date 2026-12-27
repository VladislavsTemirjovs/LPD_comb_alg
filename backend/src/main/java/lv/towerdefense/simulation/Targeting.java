package lv.towerdefense.simulation;

import lv.towerdefense.domain.TargetPriority;

import java.util.Comparator;
import java.util.List;

/**
 * Target choice among the live enemies in range (R1 §6, Q-R1-5/6): FIRST = smallest remaining path distance to the
 * base, LAST = largest, STRONGEST = highest current HP, WEAKEST = lowest. Ties: FIRST, then the smaller enemy id.
 */
final class Targeting {

    private static final Comparator<EnemyState> FIRST =
            Comparator.comparingDouble(EnemyState::remaining).thenComparingInt(e -> e.id);

    private Targeting() {
    }

    static Comparator<EnemyState> order(TargetPriority priority) {
        return switch (priority) {
            case FIRST -> FIRST;
            case LAST -> Comparator.comparingDouble((EnemyState e) -> -e.remaining()).thenComparing(FIRST);
            case STRONGEST -> Comparator.comparingDouble((EnemyState e) -> -e.hp).thenComparing(FIRST);
            case WEAKEST -> Comparator.comparingDouble((EnemyState e) -> e.hp).thenComparing(FIRST);
        };
    }

    /** Best candidate by {@code priority}, or null if there is none. */
    static EnemyState select(List<EnemyState> candidates, TargetPriority priority) {
        return candidates.stream().min(order(priority)).orElse(null);
    }
}
