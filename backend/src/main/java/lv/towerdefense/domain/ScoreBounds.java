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
 *   <li>Implemented per-tower criteria (S1, S3, S4, S5, legacy v1 S7): best value per cell (over tower types), then the sum of the
 *       {@code maxTowers} largest of those. Ignores budget, so it is an upper bound, not necessarily reachable.</li>
 *   <li>S6 (distinct covered path cells): {@code min(|union of all options' covered cells|, U_S1)}.</li>
 *   <li>S2 (weakest route share, ppm): {@code min_r} of the share of route r that the union of ALL options covers,
 *       i.e. the best share reachable without the tower/budget limits; 0 if no routes are given.</li>
 *   <li>S7 (savings, ppm): the empty layout's value, 1 000 000 (0 if the budget is 0).</li>
 *   <li>S8 (pair synergy, ppm): sum of the {@code maxTowers·(maxTowers−1)/2} best positive pair values
 *       (decision B8-3); 0 without a pair table.</li>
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
        return compute(options, maxTowers, List.of());
    }

    public static ScoreBounds compute(List<TowerOption> options, int maxTowers, List<RouteSamples> routes) {
        return compute(options, maxTowers, routes, 0);
    }

    public static ScoreBounds compute(List<TowerOption> options, int maxTowers, List<RouteSamples> routes,
                                      int budget) {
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
        Set<RouteSample> routeUnion = new HashSet<>();
        options.forEach(o -> routeUnion.addAll(o.getCoveredRouteSamples()));
        upper.put(Criterion.S2_WEAKEST_ROUTE, (long) DefensePlan.weakestRoutePpm(routes, routeUnion));
        upper.put(Criterion.S7_SAVINGS, (long) DefensePlan.savingsPpm(0, budget));
        upper.put(Criterion.S8_SYNERGY, s8Bound(options, maxTowers));
        return new ScoreBounds(upper);
    }

    /**
     * U_S8 (decision B8-3): the sum of the {@code maxTowers·(maxTowers−1)/2} largest positive pair values. Ignores
     * which pairs can coexist, so it is an upper bound, not necessarily reachable; 0 without a pair table.
     */
    static long s8Bound(List<TowerOption> options, int maxTowers) {
        List<Integer> positive = new java.util.ArrayList<>();
        for (TowerOption o : options) {
            o.getPairSynergy().forEach((partner, v) -> {
                if (v > 0 && o.getId().compareTo(partner) < 0) {
                    positive.add(v);
                }
            });
        }
        long pairs = (long) maxTowers * (maxTowers - 1) / 2;
        return positive.stream().sorted(Comparator.reverseOrder()).limit(pairs).mapToLong(Integer::longValue).sum();
    }
}
