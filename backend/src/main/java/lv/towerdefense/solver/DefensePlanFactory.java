package lv.towerdefense.solver;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.evaluation.RouteCoverage;
import lv.towerdefense.scenario.ScenarioValidator;

import java.util.ArrayList;
import java.util.List;

/**
 * Builds the uninitialized Timefold problem from a validated scenario.
 * <ul>
 *   <li>Value range: {@link TowerOption#EMPTY} first, then for each buildable cell (scenario order) each tower type
 *       (scenario order). Options exist only for buildable cells, so illegal cells are impossible by construction.
 *       Each option's S1 route coverage is computed here, once, before solving.</li>
 *   <li>Entities: exactly {@code maxTowers} slots {@code slot-0 .. slot-(maxTowers-1)}, all unassigned. Because there
 *       are only {@code maxTowers} slots, at most {@code maxTowers} towers can ever be built (invariant H3).</li>
 * </ul>
 */
public final class DefensePlanFactory {

    private DefensePlanFactory() {
    }

    public static DefensePlan fromScenario(Scenario scenario) {
        ScenarioValidator.validate(scenario);
        return new DefensePlan(scenario.id(), scenario.map(), scenario.towerTypes(), scenario.budget(),
                scenario.maxTowers(), buildOptions(scenario), buildSlots(scenario.maxTowers()));
    }

    static List<TowerOption> buildOptions(Scenario scenario) {
        List<BuildableCell> cells = scenario.map().buildableCells();
        List<TowerType> types = scenario.towerTypes();
        List<TowerOption> options = new ArrayList<>(1 + cells.size() * types.size());
        options.add(TowerOption.EMPTY);
        for (BuildableCell cell : cells) {
            for (TowerType type : types) {
                int coverage = RouteCoverage.coveredSamples(cell.position(), type.range(), scenario.map().route());
                options.add(TowerOption.of(cell, type, coverage));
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
