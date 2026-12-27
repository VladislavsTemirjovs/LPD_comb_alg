package lv.towerdefense.solver;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.ScoreBounds;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.evaluation.CostEfficiency;
import lv.towerdefense.evaluation.OptionEvaluator;
import lv.towerdefense.evaluation.PathSamples;
import lv.towerdefense.scenario.ScenarioValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the uninitialized Timefold problem from a validated scenario.
 * <ul>
 *   <li>Value range: {@link TowerOption#EMPTY} first, then for each buildable cell (scenario order) each tower type
 *       (scenario order). Options exist only for buildable cells, so illegal cells are impossible by construction.
 *       Each option's single-tower metrics (S1, S3, S7 and the covered path cells for S6) are computed here, once, before solving.</li>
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
        ScenarioValidator.validate(scenario);
        long start = System.nanoTime();
        List<TowerOption> options = buildOptions(scenario);
        weights = weights.withBounds(ScoreBounds.compute(options, scenario.maxTowers()));
        long millis = (System.nanoTime() - start) / 1_000_000;
        DefensePlan plan = new DefensePlan(scenario.id(), scenario.map(), scenario.towerTypes(), scenario.budget(),
                scenario.maxTowers(), weights, options, buildSlots(scenario.maxTowers()));
        plan.setPrecomputeMillis(millis);
        return plan;
    }

    static List<TowerOption> buildOptions(Scenario scenario) {
        List<BuildableCell> cells = scenario.map().buildableCells();
        List<TowerType> types = scenario.towerTypes();
        List<TowerOption> options = new ArrayList<>(1 + cells.size() * types.size());
        options.add(TowerOption.EMPTY);
        PathSamples samples = PathSamples.of(scenario.map());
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
                        CostEfficiency.relative(m.routeCoverage(), type.price(), bestCoverage, bestPrice))));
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
