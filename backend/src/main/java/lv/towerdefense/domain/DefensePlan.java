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

    /** All values a slot may take: {@link TowerOption#EMPTY} first, then every (buildable cell, tower type) pair. */
    @ValueRangeProvider
    @ProblemFactCollectionProperty
    private List<TowerOption> towerOptions;

    @PlanningEntityCollectionProperty
    private List<TowerPlacement> placements;

    @PlanningScore
    private HardSoftScore score;

    public DefensePlan() {
    }

    public DefensePlan(String scenarioId, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers,
                       List<TowerOption> towerOptions, List<TowerPlacement> placements) {
        this.scenarioId = scenarioId;
        this.map = map;
        this.towerTypes = towerTypes;
        this.limits = new DefenseLimits(budget, maxTowers);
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

    /** Number of slots with a real tower. */
    public long getActiveTowerCount() {
        return placements.stream().filter(TowerPlacement::isActive).count();
    }
}
