package lv.towerdefense.domain;

import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Fixed per-instance upper bound {@code U_c} of every criterion, used to normalise {@code S_c / U_c} into [0, 1].
 * Computed once from the option list before solving, never from solver output.
 * <ul>
 *   <li>Implemented per-tower criteria (S1, S3, S7): best value per cell (over tower types), then the sum of the
 *       {@code maxTowers} largest of those. Ignores budget, so it is an upper bound, not necessarily reachable.</li>
 *   <li>S6 (distinct covered path cells): {@code min(|union of all options' covered cells|, U_S1)}.</li>
 *   <li>Criteria that are not implemented yet (S2, S4, S5, S8): 0. Their weight must be 0
 *       ({@link EvaluationWeights}), so the bound is never used.</li>
 * </ul>
 */
public record ScoreBounds(Map<Criterion, Long> upper) {

    public ScoreBounds {
        EnumMap<Criterion, Long> copy = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            long u = upper.getOrDefault(c, 0L);
            if (u < 0) {
                throw new IllegalArgumentException("bound of " + c + " must be >= 0");
            }
            copy.put(c, u);
        }
        upper = Collections.unmodifiableMap(copy);
    }

    public long of(Criterion c) {
        return upper.get(c);
    }

    public static ScoreBounds compute(List<TowerOption> options, int maxTowers) {
        EnumMap<Criterion, Long> upper = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            if (!c.isImplemented() || !c.isPerTower()) {
                continue;
            }
            Map<String, Integer> bestPerCell = new HashMap<>();
            for (TowerOption o : options) {
                if (!o.isEmpty()) {
                    bestPerCell.merge(o.getCell().id(), o.rawValue(c), Math::max);
                }
            }
            long sum = bestPerCell.values().stream().sorted(Comparator.reverseOrder()).limit(maxTowers)
                    .mapToLong(Integer::longValue).sum();
            upper.put(c, sum);
        }
        Set<Integer> union = new HashSet<>();
        options.forEach(o -> union.addAll(o.getCoveredSamples()));
        upper.put(Criterion.S6_UNIQUE_COVERAGE, Math.min(union.size(), upper.get(Criterion.S1_COVERAGE)));
        return new ScoreBounds(upper);
    }
}
