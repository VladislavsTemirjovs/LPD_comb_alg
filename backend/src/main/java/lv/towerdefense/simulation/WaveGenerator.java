package lv.towerdefense.simulation;

import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.WaveRules;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic wave scripts from the rules catalog (R1 §5, no randomness). For wave {@code n}:
 * <ul>
 *   <li>count {@code N = countBase + floor(n / countDivisor)};</li>
 *   <li>hit points {@code baseHp × (1 + hpGrowthPerWave × (n − 1))};</li>
 *   <li>spawn interval {@code max(intervalMin, intervalStart − intervalStep × (n − 1))}, enemy {@code j} spawns at
 *       {@code j × interval};</li>
 *   <li>composition: only types unlocked by wave {@code n} ({@code firstWave ≤ n}), counts by the largest remainder
 *       method on the composition weights (remainder ties: earlier composition entry first);</li>
 *   <li>order: types take turns in composition order, skipping types whose count is used up (so a wave is not "all
 *       tanks at the end");</li>
 *   <li>route: {@code ROUND_ROBIN} enemy {@code j} → route {@code j mod R} (map order); {@code SHARES} smooth weighted
 *       round robin over the routes in map order (exact proportions in every cycle of Σshares enemies; ties: earlier
 *       route).</li>
 * </ul>
 */
public final class WaveGenerator {

    private WaveGenerator() {
    }

    public static int count(WaveRules w, int n) {
        return w.countBase() + n / w.countDivisor();
    }

    public static double hpMultiplier(WaveRules w, int n) {
        return 1.0 + w.hpGrowthPerWave() * (n - 1);
    }

    public static double interval(WaveRules w, int n) {
        return Math.max(w.intervalMin(), w.intervalStart() - w.intervalStep() * (n - 1));
    }

    /** @throws IllegalArgumentException if {@code n} is outside 1..waves or no composition type is unlocked */
    public static WavePlan generate(GameRules rules, List<Route> routes, RouteAssignment assignment, int n) {
        WaveRules w = rules.waves();
        if (n < 1 || n > w.waves()) {
            throw new IllegalArgumentException("wave must be in 1.." + w.waves() + ", was " + n);
        }
        Map<String, EnemyType> byId = new LinkedHashMap<>();
        rules.enemyTypes().forEach(e -> byId.put(e.id(), e));

        List<EnemyType> types = new ArrayList<>();
        List<Integer> weights = new ArrayList<>();
        for (WaveRules.EnemyWeight ew : w.composition()) {
            EnemyType t = byId.get(ew.enemyType());
            if (t != null && t.firstWave() <= n) {
                types.add(t);
                weights.add(ew.weight());
            }
        }
        if (types.isEmpty()) {
            throw new IllegalArgumentException("no enemy type of the composition is unlocked in wave " + n);
        }
        int total = count(w, n);
        int[] counts = largestRemainder(weights, total);

        Map<String, Integer> composition = new LinkedHashMap<>();
        for (int i = 0; i < types.size(); i++) {
            composition.put(types.get(i).id(), counts[i]);
        }
        List<String> routeOrder = routeSequence(routes, assignment, total);
        double hpMult = hpMultiplier(w, n);
        double interval = interval(w, n);

        List<SpawnPlan> spawns = new ArrayList<>(total);
        int[] left = counts.clone();
        int turn = 0;
        while (spawns.size() < total) {
            int i = turn % types.size();
            turn++;
            if (left[i] == 0) {
                continue;
            }
            left[i]--;
            int j = spawns.size();
            EnemyType t = types.get(i);
            spawns.add(new SpawnPlan(j, t, t.baseHp() * hpMult, routeOrder.get(j), j * interval));
        }
        return new WavePlan(n, interval, hpMult, composition, List.copyOf(spawns));
    }

    /** Integer counts proportional to {@code weights} that add up to {@code total}. */
    static int[] largestRemainder(List<Integer> weights, int total) {
        int sum = weights.stream().mapToInt(Integer::intValue).sum();
        int[] counts = new int[weights.size()];
        long[] remainder = new long[weights.size()];   // numerator over sum, exact
        int assigned = 0;
        for (int i = 0; i < weights.size(); i++) {
            long q = (long) weights.get(i) * total;
            counts[i] = (int) (q / sum);
            remainder[i] = q % sum;
            assigned += counts[i];
        }
        for (int k = assigned; k < total; k++) {
            int best = 0;
            for (int i = 1; i < remainder.length; i++) {
                if (remainder[i] > remainder[best]) {
                    best = i;
                }
            }
            counts[best]++;
            remainder[best] = -1;
        }
        return counts;
    }

    /** Route id of each of the first {@code count} enemies. */
    static List<String> routeSequence(List<Route> routes, RouteAssignment assignment, int count) {
        List<String> ids = routes.stream().map(Route::id).toList();
        List<String> out = new ArrayList<>(count);
        if (assignment == null || assignment.mode() == RouteAssignment.Mode.ROUND_ROBIN) {
            for (int j = 0; j < count; j++) {
                out.add(ids.get(j % ids.size()));
            }
            return out;
        }
        int[] weight = new int[ids.size()];
        int sum = 0;
        for (int r = 0; r < ids.size(); r++) {
            weight[r] = assignment.shares().getOrDefault(ids.get(r), 0);
            sum += weight[r];
        }
        int[] current = new int[ids.size()];
        for (int j = 0; j < count; j++) {
            int best = -1;
            for (int r = 0; r < ids.size(); r++) {
                current[r] += weight[r];
                if (weight[r] > 0 && (best < 0 || current[r] > current[best])) {
                    best = r;
                }
            }
            current[best] -= sum;
            out.add(ids.get(best));
        }
        return out;
    }
}
