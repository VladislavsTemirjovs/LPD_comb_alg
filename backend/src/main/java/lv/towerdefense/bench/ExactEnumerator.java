package lv.towerdefense.bench;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.RouteSample;
import lv.towerdefense.domain.RouteSamples;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.DefensePlanFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * D4 — exact static optimum of the soft score by full enumeration (tiny instances only). Enumerates every feasible
 * layout: a set of distinct-cell tower options with at most maxTowers towers and total price within budget (the
 * empty layout included); slot order is irrelevant, so each set is visited once. The score of a layout is computed
 * incrementally exactly as the constraints define it: per-tower points (S1, S3, S4, S5, legacy), S6 = distinct
 * covered samples · points(1), S2 = points(min_r ppm_r), S7 = points(savings ppm), S8 = Σ points(pair ppm).
 * {@link #solve} re-checks the optimum with {@link DefensePlan#criterionPoints} (the score Timefold uses).
 * Cost: O(#feasible layouts · (maxTowers + coverage of one option)).
 */
public final class ExactEnumerator {

    public record Result(long bestSoft, List<TowerOption> best, long optimalLayouts, long layouts, long millis) {
    }

    private final DefensePlan plan;
    private final TowerOption[] o;
    private final int n, budget, maxTowers;
    private final long[] per;
    private final long[][] pair;
    private final int[][] samples, routeSamples;
    private final int[] cellOf;
    private final int[] routeOfRs, sampleCount, rsCount, routeCovered, cellUsed;
    private final List<RouteSamples> routes;
    private final long s6Point;
    private final boolean s2, s7;
    private final EvaluationWeights w;
    private final long layoutLimit;

    private long best = Long.MIN_VALUE, optimal, layouts;
    private int[] bestIdx = new int[0];
    private int unique;

    private ExactEnumerator(DefensePlan plan, long layoutLimit) {
        this.plan = plan;
        this.layoutLimit = layoutLimit;
        w = plan.getWeights();
        o = plan.getTowerOptions().stream().filter(x -> !x.isEmpty()).toArray(TowerOption[]::new);
        n = o.length;
        budget = plan.getBudget();
        maxTowers = plan.getMaxTowers();
        routes = plan.getRouteSamples();
        Map<RouteSamples, Integer> routeIndex = new IdentityHashMap<>();
        for (int r = 0; r < routes.size(); r++) {
            routeIndex.put(routes.get(r), r);
        }
        Map<Integer, Integer> sampleId = new HashMap<>();
        Map<RouteSample, Integer> rsId = new HashMap<>();
        List<Integer> rsRoute = new ArrayList<>();
        Map<String, Integer> cellId = new HashMap<>();
        per = new long[n];
        samples = new int[n][];
        routeSamples = new int[n][];
        cellOf = new int[n];
        for (int i = 0; i < n; i++) {
            for (Criterion c : Criterion.values()) {
                if (c != Criterion.S2_WEAKEST_ROUTE && c != Criterion.S6_UNIQUE_COVERAGE
                        && c != Criterion.S7_SAVINGS && c != Criterion.S8_SYNERGY && w.weight(c) != 0) {
                    per[i] += w.points(c, o[i].rawValue(c));
                }
            }
            samples[i] = o[i].getCoveredSamples().stream().mapToInt(s -> sampleId.computeIfAbsent(s, k -> sampleId.size()))
                    .toArray();
            routeSamples[i] = o[i].getCoveredRouteSamples().stream().mapToInt(rs -> rsId.computeIfAbsent(rs, k -> {
                rsRoute.add(routeIndex.get(rs.route()));
                return rsRoute.size() - 1;
            })).toArray();
            cellOf[i] = cellId.computeIfAbsent(o[i].getCell().id(), k -> cellId.size());
        }
        routeOfRs = rsRoute.stream().mapToInt(Integer::intValue).toArray();
        sampleCount = new int[sampleId.size()];
        rsCount = new int[rsRoute.size()];
        routeCovered = new int[routes.size()];
        cellUsed = new int[cellId.size()];
        pair = new long[n][];
        boolean s8 = w.weight(Criterion.S8_SYNERGY) != 0;
        for (int i = 0; i < n; i++) {
            pair[i] = new long[n];
            if (s8) {
                for (int j = 0; j < n; j++) {
                    pair[i][j] = w.points(Criterion.S8_SYNERGY, o[i].pairSynergyPpm(o[j]));
                }
            }
        }
        s6Point = w.weight(Criterion.S6_UNIQUE_COVERAGE) != 0 ? w.points(Criterion.S6_UNIQUE_COVERAGE, 1) : 0;
        s2 = w.weight(Criterion.S2_WEAKEST_ROUTE) != 0 && !routes.isEmpty();
        s7 = w.weight(Criterion.S7_SAVINGS) != 0;
    }

    /**
     * Enumerates all feasible layouts of {@code plan} (its weights, budget and maxTowers), checks the optimum against
     * the plan's own score, and leaves the plan's slots holding one optimal layout. Throws if more than
     * {@code layoutLimit} layouts would be visited.
     */
    public static Result solve(DefensePlan plan, long layoutLimit) {
        long t0 = System.nanoTime();
        ExactEnumerator e = new ExactEnumerator(plan, layoutLimit);
        e.rec(new int[e.maxTowers], 0, 0, 0, 0);
        List<TowerOption> best = new ArrayList<>();
        for (int i : e.bestIdx) {
            best.add(e.o[i]);
        }
        TowerOption empty = plan.getTowerOptions().stream().filter(TowerOption::isEmpty).findFirst().orElseThrow();
        List<TowerPlacement> slots = plan.getPlacements();
        for (int s = 0; s < slots.size(); s++) {
            slots.get(s).setOption(s < best.size() ? best.get(s) : empty);
        }
        long check = InitialSolutions.softScore(plan);
        if (check != e.best) {
            throw new IllegalStateException("enumerated optimum " + e.best + " != plan score " + check);
        }
        return new Result(e.best, List.copyOf(best), e.optimal, e.layouts, (System.nanoTime() - t0) / 1_000_000);
    }

    private void rec(int[] idx, int k, int start, int price, long perAndPairs) {
        evaluate(idx, k, price, perAndPairs);
        if (k == maxTowers) {
            return;
        }
        for (int c = start; c < n; c++) {
            if (price + o[c].getPrice() > budget || cellUsed[cellOf[c]] != 0) {
                continue;
            }
            long add = per[c];
            for (int q = 0; q < k; q++) {
                add += pair[idx[q]][c];
            }
            idx[k] = c;
            push(c, +1);
            rec(idx, k + 1, c + 1, price + o[c].getPrice(), perAndPairs + add);
            push(c, -1);
        }
    }

    private void push(int c, int d) {
        cellUsed[cellOf[c]] += d;
        for (int s : samples[c]) {
            int before = sampleCount[s];
            sampleCount[s] += d;
            if (before == 0 && d > 0) {
                unique++;
            } else if (sampleCount[s] == 0 && d < 0) {
                unique--;
            }
        }
        for (int s : routeSamples[c]) {
            int before = rsCount[s];
            rsCount[s] += d;
            if (before == 0 && d > 0) {
                routeCovered[routeOfRs[s]]++;
            } else if (rsCount[s] == 0 && d < 0) {
                routeCovered[routeOfRs[s]]--;
            }
        }
    }

    private void evaluate(int[] idx, int k, int price, long perAndPairs) {
        if (++layouts > layoutLimit) {
            throw new IllegalStateException("more than " + layoutLimit + " layouts: instance too large for enumeration");
        }
        long s = perAndPairs + unique * s6Point;
        if (s2) {
            int min = Integer.MAX_VALUE;
            for (int r = 0; r < routes.size(); r++) {
                min = Math.min(min, routes.get(r).ppm(routeCovered[r]));
            }
            s += w.points(Criterion.S2_WEAKEST_ROUTE, min);
        }
        if (s7) {
            s += w.points(Criterion.S7_SAVINGS, DefensePlan.savingsPpm(price, budget));
        }
        if (s > best) {
            best = s;
            optimal = 0;
            bestIdx = java.util.Arrays.copyOf(idx, k);
        }
        if (s == best) {
            optimal++;
        }
    }

    /**
     * Arguments: {@code [--weights PROFILE_S1_S8|S1=2,...] [--limit maxLayouts] files...}. Prints one CSV row per
     * instance: the exact optimum, number of optimal and of all feasible layouts, time, and the battle of the optimum.
     */
    public static void main(String[] args) throws Exception {
        String weights = "PROFILE_S1_S8";
        long limit = 2_000_000_000L;
        List<String> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--weights" -> weights = args[++i];
                case "--limit" -> limit = Long.parseLong(args[++i]);
                default -> files.add(args[i]);
            }
        }
        System.out.println("instance,weights,options,layouts,optimalLayouts,bestSoft,ms,towers,price,budget,waves,baseHp,layout");
        for (String f : files) {
            Scenario sc = InstanceProfiler.load(Path.of(f));
            DefensePlan plan = DefensePlanFactory.fromScenario(sc, BenchmarkRunner.weights(weights));
            Result r = solve(plan, limit);
            BattleResult b = new BattleSimulator(sc, r.best()).runFullBattle(false);
            System.out.printf(Locale.ROOT, "%s,%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s%n", sc.id(), weights.replace(',', ';'),
                    plan.getTowerOptions().size() - 1, r.layouts(), r.optimalLayouts(), r.bestSoft(), r.millis(),
                    r.best().size(), r.best().stream().mapToInt(TowerOption::getPrice).sum(), sc.budget(),
                    b.wavesCompleted(), b.baseHpRemaining(),
                    String.join(" ", r.best().stream().map(TowerOption::getId).toList()));
        }
    }
}
