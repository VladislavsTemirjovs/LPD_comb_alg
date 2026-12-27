package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.solution.PlanningEntityCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.PlanningScore;
import ai.timefold.solver.core.api.domain.solution.PlanningSolution;
import ai.timefold.solver.core.api.domain.solution.ProblemFactCollectionProperty;
import ai.timefold.solver.core.api.domain.solution.ProblemFactProperty;
import ai.timefold.solver.core.api.domain.valuerange.ValueRangeProvider;
import ai.timefold.solver.core.api.score.HardSoftScore;

import java.util.List;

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

    /** Which soft criteria count and how much. */
    @ProblemFactProperty
    private EvaluationWeights weights;

    /** All values a slot may take: {@link TowerOption#EMPTY} first, then every (buildable cell, tower type) pair. */
    @ValueRangeProvider
    @ProblemFactCollectionProperty
    private List<TowerOption> towerOptions;

    @PlanningEntityCollectionProperty
    private List<TowerPlacement> placements;

    @PlanningScore
    private HardSoftScore score;

    /** Wall-clock time spent precomputing option metrics (not part of solving). */
    private long precomputeMillis;

    public DefensePlan() {
    }

    public DefensePlan(String scenarioId, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers,
                       EvaluationWeights weights, List<TowerOption> towerOptions, List<TowerPlacement> placements) {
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

    public List<TowerPlacement> getPlacements() {
        return placements;
    }

    public long getPrecomputeMillis() {
        return precomputeMillis;
    }

    public void setPrecomputeMillis(long precomputeMillis) {
        this.precomputeMillis = precomputeMillis;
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

    /**
     * Raw layout value of criterion {@code c}: sum over built towers, or for S6 the distinct covered path cells;
     * 0 for a criterion that is not implemented yet ({@link Criterion#isImplemented()}).
     */
    public long criterionRaw(Criterion c) {
        if (!c.isImplemented()) {
            return 0;
        }
        if (c == Criterion.S6_UNIQUE_COVERAGE) {
            return getUniqueRouteCoverage();
        }
        return placements.stream().filter(TowerPlacement::isActive)
                .mapToLong(p -> p.getOption().rawValue(c)).sum();
    }

    /**
     * Soft points of criterion {@code c}, computed per match exactly as the score rule does (one rounding per tower,
     * or per covered sample for S6); 0 if the criterion's weight is 0. The sum over all criteria equals the soft
     * score.
     */
    public long criterionPoints(Criterion c) {
        if (weights.weight(c) == 0) {
            return 0;
        }
        if (c == Criterion.S6_UNIQUE_COVERAGE) {
            return getUniqueRouteCoverage() * weights.points(c, 1);
        }
        return placements.stream().filter(TowerPlacement::isActive)
                .mapToLong(p -> weights.points(c, p.getOption().rawValue(c))).sum();
    }

    /** Number of slots with a real tower. */
    public long getActiveTowerCount() {
        return placements.stream().filter(TowerPlacement::isActive).count();
    }
}
