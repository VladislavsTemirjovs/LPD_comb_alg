package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.domain.solution.ProblemFactCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.ProblemFactProperty;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.score.HardSoftScore;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The whole solution: scenario facts, the value range of tower options, the tower slots and the score.
 */
@PlanningSolution
public class DefensePlan {

    private String scenarioId;

    @ProblemFactProperty
    private GameMap map;

    @ProblemFactCollectionProperty
    private List<TowerType> towerTypes;

    @ProblemFactProperty
    private DefenseLimits limits;

    /** U1: the user's tower type limits (H4); {@link TowerTypeLimits#NONE} = no limits. */
    @ProblemFactProperty
    private TowerTypeLimits typeLimits = TowerTypeLimits.NONE;

    /** Which soft criteria count and how much. */
    @ProblemFactProperty
    private EvaluationWeights weights;

    /** All values a slot may take: {@link TowerOption#EMPTY} first, then every (buildable cell, tower type) pair. */
    @ValueRangeProvider
    @ProblemFactCollectionProperty
    private List<TowerOption> towerOptions;

    /** Sample sets P_r of the routes (S2), in route order. */
    @ProblemFactCollectionProperty
    private List<RouteSamples> routeSamples;

    @PlanningEntityCollectionProperty
    private List<TowerPlacement> placements;

    @PlanningScore
    private HardSoftScore score;

    /** Wall-clock time spent precomputing option geometry metrics (not part of solving; wave table separate). */
    private long precomputeMillis;

    /** Provenance and cost of the independent-wave table (S4/S5); {@code null} for scenarios without rules. */
    private lv.towerdefense.evaluation.WaveTableCache.Info waveTableInfo;

    /** Provenance and cost of the S8 pair table; {@code null} when S8 has no weight or there are no rules. */
    private lv.towerdefense.evaluation.WaveTableCache.Info pairTableInfo;

    /** Positive S8 pairs, best first (option ids), source of SynergyMove; empty without a pair table. Not a fact. */
    private List<SynergyPair> synergyPairs = List.of();

    public DefensePlan() {
    }

    public DefensePlan(String scenarioId, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers,
                       EvaluationWeights weights, List<TowerOption> towerOptions, List<TowerPlacement> placements) {
        this(scenarioId, map, towerTypes, budget, maxTowers, weights, towerOptions, List.of(), placements);
    }

    public DefensePlan(String scenarioId, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers,
                       EvaluationWeights weights, List<TowerOption> towerOptions, List<RouteSamples> routeSamples,
                       List<TowerPlacement> placements) {
        this.routeSamples = routeSamples;
        this.scenarioId = scenarioId;
        this.map = map;
        this.towerTypes = towerTypes;
        this.limits = new DefenseLimits(budget, maxTowers);
        this.weights = weights;
        this.towerOptions = towerOptions;
        this.placements = placements;
    }

    public String getScenarioId() {
        return scenarioId;
    }

    public GameMap getMap() {
        return map;
    }

    public List<TowerType> getTowerTypes() {
        return towerTypes;
    }

    public DefenseLimits getLimits() {
        return limits;
    }

    public TowerTypeLimits getTypeLimits() {
        return typeLimits;
    }

    /** Sets the tower type limits (before solving); {@code null} = no limits. */
    public void setTypeLimits(TowerTypeLimits typeLimits) {
        this.typeLimits = typeLimits == null ? TowerTypeLimits.NONE : typeLimits;
    }

    public EvaluationWeights getWeights() {
        return weights;
    }

    public int getBudget() {
        return limits.budget();
    }

    public int getMaxTowers() {
        return limits.maxTowers();
    }

    public List<TowerOption> getTowerOptions() {
        return towerOptions;
    }

    public List<RouteSamples> getRouteSamples() {
        return routeSamples;
    }

    public List<TowerPlacement> getPlacements() {
        return placements;
    }

    public long getPrecomputeMillis() {
        return precomputeMillis;
    }

    public void setPrecomputeMillis(long precomputeMillis) {
        this.precomputeMillis = precomputeMillis;
    }

    public lv.towerdefense.evaluation.WaveTableCache.Info getWaveTableInfo() {
        return waveTableInfo;
    }

    public void setWaveTableInfo(lv.towerdefense.evaluation.WaveTableCache.Info waveTableInfo) {
        this.waveTableInfo = waveTableInfo;
    }

    public lv.towerdefense.evaluation.WaveTableCache.Info getPairTableInfo() {
        return pairTableInfo;
    }

    public void setPairTableInfo(lv.towerdefense.evaluation.WaveTableCache.Info pairTableInfo) {
        this.pairTableInfo = pairTableInfo;
    }

    public List<SynergyPair> getSynergyPairs() {
        return synergyPairs;
    }

    public void setSynergyPairs(List<SynergyPair> synergyPairs) {
        this.synergyPairs = List.copyOf(synergyPairs);
    }

    public HardSoftScore getScore() {
        return score;
    }

    public void setScore(HardSoftScore score) {
        this.score = score;
    }

    /** Sum of prices of all active placements. */
    public int getTotalPrice() {
        return placements.stream().filter(TowerPlacement::isActive).mapToInt(p -> p.getOption().getPrice()).sum();
    }

    /** S6 raw value: number of distinct route samples covered by at least one active tower. */
    public int getUniqueRouteCoverage() {
        return (int) placements.stream().filter(TowerPlacement::isActive)
                .flatMap(p -> p.getOption().getCoveredSamples().stream()).distinct().count();
    }

    /** Covered distinct cells per route (S2 detail), keyed by route, in route order; 0 for an uncovered route. */
    public Map<RouteSamples, Integer> getRouteCoverage() {
        return routeCoverage(routeSamples, activeRouteSamples());
    }

    /** S2 raw value: coverage share of the weakest route in ppm; 0 without routes. */
    public int getWeakestRouteCoveragePpm() {
        return weakestRoutePpm(routeSamples, activeRouteSamples());
    }

    private Set<RouteSample> activeRouteSamples() {
        Set<RouteSample> covered = new HashSet<>();
        placements.stream().filter(TowerPlacement::isActive)
                .forEach(p -> covered.addAll(p.getOption().getCoveredRouteSamples()));
        return covered;
    }

    static Map<RouteSamples, Integer> routeCoverage(List<RouteSamples> routes, Set<RouteSample> covered) {
        Map<RouteSamples, Integer> count = new LinkedHashMap<>();
        routes.forEach(r -> count.put(r, 0));
        covered.forEach(s -> count.merge(s.route(), 1, Integer::sum));
        return count;
    }

    /** {@code min_r ppm(|covered ∩ P_r|)} over {@code routes}; 0 if there are no routes. */
    public static int weakestRoutePpm(List<RouteSamples> routes, Set<RouteSample> covered) {
        return routeCoverage(routes, covered).entrySet().stream()
                .mapToInt(e -> e.getKey().ppm(e.getValue())).min().orElse(0);
    }

    /**
     * S7 savings share in ppm: {@code round_half_up(10^6 · (budget − spent) / budget)}; 0 if the budget is 0 or
     * overspent (an infeasible layout earns no savings bonus).
     */
    public static int savingsPpm(int spent, int budget) {
        if (budget <= 0 || spent >= budget) {
            return 0;
        }
        return (int) ((2L * 1_000_000 * (budget - spent) + budget) / (2L * budget));
    }

    /** S7 raw value of the current layout (ppm). */
    public int getSavingsPpm() {
        return savingsPpm(getTotalPrice(), getBudget());
    }

    /**
     * Raw layout value of criterion {@code c}: sum over built towers, for S6 the distinct covered path cells, for S2
     * the weakest route's coverage share in ppm;
     * 0 for a criterion that is not implemented yet ({@link Criterion#isImplemented()}).
     */
    public long criterionRaw(Criterion c) {
        if (!c.isImplemented()) {
            return 0;
        }
        if (c == Criterion.S6_UNIQUE_COVERAGE) {
            return getUniqueRouteCoverage();
        }
        if (c == Criterion.S2_WEAKEST_ROUTE) {
            return getWeakestRouteCoveragePpm();
        }
        if (c == Criterion.S7_SAVINGS) {
            return getSavingsPpm();
        }
        if (c == Criterion.S8_SYNERGY) {
            return activePairs().mapToLong(p -> p[0].getOption().pairSynergyPpm(p[1].getOption())).sum();
        }
        return placements.stream().filter(TowerPlacement::isActive)
                .mapToLong(p -> p.getOption().rawValue(c)).sum();
    }

    /**
     * Soft points of criterion {@code c}, computed per match exactly as the score rule does (one rounding per tower,
     * per covered sample for S6, once for the layout's weakest route for S2); 0 if the criterion's weight is 0. The sum over all criteria equals the soft
     * score.
     */
    public long criterionPoints(Criterion c) {
        if (weights.weight(c) == 0) {
            return 0;
        }
        if (c == Criterion.S6_UNIQUE_COVERAGE) {
            return getUniqueRouteCoverage() * weights.points(c, 1);
        }
        if (c == Criterion.S2_WEAKEST_ROUTE) {
            return routeSamples.isEmpty() ? 0 : weights.points(c, getWeakestRouteCoveragePpm());
        }
        if (c == Criterion.S7_SAVINGS) {
            return placements.isEmpty() ? 0 : weights.points(c, getSavingsPpm());
        }
        if (c == Criterion.S8_SYNERGY) {
            return activePairs().mapToLong(p -> weights.points(c, p[0].getOption().pairSynergyPpm(p[1].getOption())))
                    .sum();
        }
        return placements.stream().filter(TowerPlacement::isActive)
                .mapToLong(p -> weights.points(c, p.getOption().rawValue(c))).sum();
    }

    /** All unordered pairs of active slots (S8). */
    private java.util.stream.Stream<TowerPlacement[]> activePairs() {
        List<TowerPlacement> active = placements.stream().filter(TowerPlacement::isActive).toList();
        java.util.stream.Stream.Builder<TowerPlacement[]> b = java.util.stream.Stream.builder();
        for (int i = 0; i < active.size(); i++) {
            for (int j = i + 1; j < active.size(); j++) {
                b.add(new TowerPlacement[]{active.get(i), active.get(j)});
            }
        }
        return b.build();
    }

    /** Number of slots with a real tower. */
    public long getActiveTowerCount() {
        return placements.stream().filter(TowerPlacement::isActive).count();
    }
}
