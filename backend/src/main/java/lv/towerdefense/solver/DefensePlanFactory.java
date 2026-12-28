package lv.towerdefense.solver;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.ScoreBounds;
import lv.towerdefense.evaluation.WaveTable;
import lv.towerdefense.evaluation.WaveTableCache;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.evaluation.CostEfficiency;
import lv.towerdefense.evaluation.OptionEvaluator;
import lv.towerdefense.evaluation.PathSamples;
import lv.towerdefense.scenario.ScenarioValidator;

import lv.towerdefense.domain.SynergyPair;
import lv.towerdefense.evaluation.PairTable;
import lv.towerdefense.evaluation.PairTableCache;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the uninitialized Timefold problem from a validated scenario.
 * <ul>
 *   <li>Value range: {@link TowerOption#EMPTY} first, then for each buildable cell (scenario order) each tower type
 *       (scenario order). Options exist only for buildable cells, so illegal cells are impossible by construction.
 *       Each option's single-tower metrics (S1, S3, S7, the covered path cells for S6 and the covered cells per route
 *       for S2) are computed here, once, before solving; S4/S5 come from the independent-wave table
 *       ({@link WaveTableCache}: RAM, optional file, else simulation). The routes' sample sets P_r (S2) become problem facts.</li>
 *   <li>Entities: exactly {@code maxTowers} slots {@code slot-0 .. slot-(maxTowers-1)}, all unassigned. Because there
 *       are only {@code maxTowers} slots, at most {@code maxTowers} towers can ever be built (invariant H3).</li>
 * </ul>
 */
public final class DefensePlanFactory {

    private DefensePlanFactory() {
    }

    /** Default evaluation: S1 only. */
    public static final EvaluationWeights DEFAULT_WEIGHTS = EvaluationWeights.only(Criterion.S1_COVERAGE);

    public static DefensePlan fromScenario(Scenario scenario) {
        return fromScenario(scenario, DEFAULT_WEIGHTS);
    }

    /**
     * @throws IllegalArgumentException never for weights: {@link EvaluationWeights} already rejects weights on
     *                                  criteria that are not implemented
     */
    public static DefensePlan fromScenario(Scenario scenario, EvaluationWeights weights) {
        return fromScenario(scenario, weights, false);
    }

    /**
     * @param fullPairs S8 only: simulate every feasible pair ({@code true}) instead of the overlap + sequential
     *                  candidates (decision B8-1, default); ignored when S8 has no weight
     */
    public static DefensePlan fromScenario(Scenario scenario, EvaluationWeights weights, boolean fullPairs) {
        ScenarioValidator.validate(scenario);
        long start = System.nanoTime();
        PathSamples samples = PathSamples.of(scenario.map());
        List<TowerOption> options = buildOptions(scenario, samples);
        long geometryMillis = (System.nanoTime() - start) / 1_000_000;
        WaveTableCache.Info waveInfo = null;
        WaveTableCache.Info pairInfo = null;
        List<SynergyPair> synergyPairs = List.of();
        if (scenario.rules() != null) {
            WaveTableCache.Result waves = WaveTableCache.get(scenario, options, WaveEffectiveness.INITIAL);
            options = withWaveEffectiveness(options, waves.table());
            waveInfo = waves.info();
            if (weights.weight(Criterion.S8_SYNERGY) > 0) {
                PairTableCache.Result pairs = PairTableCache.get(scenario, options, waves.table(),
                        WaveEffectiveness.INITIAL, fullPairs);
                options = withPairSynergy(options, pairs.table());
                synergyPairs = positivePairs(pairs.table());
                pairInfo = pairs.info();
            }
        } else if (weights.weight(Criterion.S8_SYNERGY) > 0) {
            throw new IllegalArgumentException("S8 needs game rules (pair simulations); scenario " + scenario.id()
                    + " has none");
        }
        weights = weights.withBounds(ScoreBounds.compute(options, scenario.maxTowers(), samples.routes(),
                scenario.budget()));
        long millis = geometryMillis;
        DefensePlan plan = new DefensePlan(scenario.id(), scenario.map(), scenario.towerTypes(), scenario.budget(),
                scenario.maxTowers(), weights, options, samples.routes(), buildSlots(scenario.maxTowers()));
        plan.setPrecomputeMillis(millis);
        plan.setWaveTableInfo(waveInfo);
        plan.setPairTableInfo(pairInfo);
        plan.setSynergyPairs(synergyPairs);
        return plan;
    }

    /** Attaches each option's S8 partner map (symmetric: both options of a pair know the value). */
    static List<TowerOption> withPairSynergy(List<TowerOption> options, PairTable table) {
        Map<String, Map<String, Integer>> byOption = new HashMap<>();
        for (PairTable.Pair p : table.pairs()) {
            if (p.s8Ppm() != 0) {
                byOption.computeIfAbsent(p.a(), k -> new HashMap<>()).put(p.b(), p.s8Ppm());
                byOption.computeIfAbsent(p.b(), k -> new HashMap<>()).put(p.a(), p.s8Ppm());
            }
        }
        List<TowerOption> out = new ArrayList<>(options.size());
        for (TowerOption o : options) {
            out.add(o.isEmpty() ? o : o.withPairSynergy(byOption.getOrDefault(o.getId(), Map.of())));
        }
        return out;
    }

    /** Positive pairs, best first; ties by ids, so the order is deterministic. */
    static List<SynergyPair> positivePairs(PairTable table) {
        return table.pairs().stream().filter(p -> p.s8Ppm() > 0)
                .map(p -> new SynergyPair(p.a(), p.b(), p.s8Ppm()))
                .sorted(Comparator.comparingInt(SynergyPair::s8Ppm).reversed()
                        .thenComparing(SynergyPair::a).thenComparing(SynergyPair::b))
                .toList();
    }

    /** Attaches each option's precomputed independent-wave effectiveness (S4/S5 and the other representative waves). */
    static List<TowerOption> withWaveEffectiveness(List<TowerOption> options, WaveTable table) {
        Map<String, Map<Integer, Integer>> byOption = table.byOption();
        List<TowerOption> out = new ArrayList<>(options.size());
        for (TowerOption o : options) {
            if (o.isEmpty()) {
                out.add(o);
            } else {
                Map<Integer, Integer> m = byOption.get(o.getId());
                if (m == null) {
                    throw new IllegalStateException("wave table " + table.signature() + " has no row for " + o.getId());
                }
                out.add(o.withWaveEffectiveness(m));
            }
        }
        return out;
    }

    static List<TowerOption> buildOptions(Scenario scenario) {
        return buildOptions(scenario, PathSamples.of(scenario.map()));
    }

    static List<TowerOption> buildOptions(Scenario scenario, PathSamples samples) {
        List<BuildableCell> cells = scenario.map().buildableCells();
        List<TowerType> types = scenario.towerTypes();
        List<TowerOption> options = new ArrayList<>(1 + cells.size() * types.size());
        options.add(TowerOption.EMPTY);
        // pass 1: single-tower metrics; pass 2: S7 needs the scenario's most efficient option
        List<OptionMetrics> metrics = new ArrayList<>(cells.size() * types.size());
        int bestCoverage = 0;
        int bestPrice = 1;
        for (BuildableCell cell : cells) {
            for (TowerType type : types) {
                OptionMetrics m = OptionEvaluator.evaluate(cell, type, samples);
                metrics.add(m);
                if (CostEfficiency.moreEfficient(m.routeCoverage(), type.price(), bestCoverage, bestPrice)) {
                    bestCoverage = m.routeCoverage();
                    bestPrice = type.price();
                }
            }
        }
        int i = 0;
        for (BuildableCell cell : cells) {
            for (TowerType type : types) {
                OptionMetrics m = metrics.get(i++);
                options.add(TowerOption.of(cell, type, m.withCostEfficiency(
                        CostEfficiency.relative(m.routeCoverage(), type.price(), bestCoverage, bestPrice)),
                        samples.routeSamples(m.coveredSamples())));
            }
        }
        return options;
    }

    static List<TowerPlacement> buildSlots(int maxTowers) {
        List<TowerPlacement> slots = new ArrayList<>(maxTowers);
        for (int i = 0; i < maxTowers; i++) {
            slots.add(new TowerPlacement("slot-" + i));
        }
        return slots;
    }
}
