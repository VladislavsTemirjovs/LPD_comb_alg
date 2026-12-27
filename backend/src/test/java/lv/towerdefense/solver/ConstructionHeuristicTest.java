package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The construction heuristic phase of solverConfig.xml on its own (local search removed): it must produce a
 * fully initialized solution, and its exact result documents the initial-solution algorithm.
 */
class ConstructionHeuristicTest {

    /** solverConfig.xml with only its first phase (the construction heuristic). */
    static SolverConfig constructionOnlyConfig() {
        SolverConfig config = SolverConfig.createFromXmlResource("solverConfig.xml");
        return config.withPhases(config.getPhaseConfigList().getFirst());
    }

    private final SolverFactory<DefensePlan> solverFactory = SolverFactory.create(constructionOnlyConfig());

    private DefensePlan solveXs() {
        DefensePlan problem = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"));
        return solverFactory.buildSolver().solve(problem);
    }

    @Test
    void everySlotIsAssignedWithAnOptionFromTheValueRange() {
        DefensePlan solution = solveXs();

        assertThat(solution.getPlacements()).hasSize(4);
        assertThat(solution.getPlacements()).allMatch(p -> p.getOption() != null);
        assertThat(solution.getPlacements()).map(TowerPlacement::getOption)
                .allMatch(o -> solution.getTowerOptions().contains(o));
        assertThat(solution.getScore()).isNotNull();
    }

    @Test
    void greedyConstructionPicksBestCoverageWithinBudget() {
        // FIRST_FIT, slot by slot, best score wins, ties -> earliest option in value-range order:
        //   slot-0: best S1 is 13 (c3-3/cannon and c4-3/cannon) -> c3-3/cannon (earlier, cells are row-major)
        //   slot-1: c3-3 is taken (collision), so c4-3/cannon (13), spent 200
        //   slot-2: best remaining option has 12 -> c4-2/cannon (first in order), spent 300
        //   slot-3: every tower would exceed the budget (hard penalty), so EMPTY
        // (R2: same total 38 as with the v1 fixture, but on derived cells; checked with an independent script)
        DefensePlan solution = solveXs();

        assertThat(solution.getPlacements()).map(p -> p.getOption().getId())
                .containsExactly("c3-3/cannon", "c4-3/cannon", "c4-2/cannon", "EMPTY");
        assertThat(solution.getScore()).isEqualTo(HardSoftScore.of(0, 38));
        assertThat(solution.getTotalPrice()).isEqualTo(300);
    }

    @Test
    void constructionBeatsTheEmptyBaseline() {
        // baseline: all slots EMPTY = 0hard/0soft
        DefensePlan solution = solveXs();

        assertThat(solution.getScore().hardScore()).isZero();
        assertThat(solution.getScore().softScore()).isPositive();
        assertThat(solution.getTotalPrice()).isLessThanOrEqualTo(solution.getBudget());
        assertThat(solution.getPlacements().stream().filter(TowerPlacement::isActive).map(TowerPlacement::getCellId))
                .doesNotHaveDuplicates();
    }

    @Test
    void constructionPassesFullAssert() {
        // FULL_ASSERT recalculates the score from scratch after every evaluated move and compares it with the
        // incremental score, so all 165 options per slot (including colliding and over-budget ones) are checked.
        SolverConfig config = constructionOnlyConfig().withEnvironmentMode(EnvironmentMode.FULL_ASSERT);
        DefensePlan problem = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"));

        DefensePlan solution = SolverFactory.<DefensePlan>create(config).buildSolver().solve(problem);

        assertThat(solution.getScore().hardScore()).isZero();
    }

    @Test
    void constructionIsDeterministic() {
        DefensePlan first = solveXs();
        DefensePlan second = solveXs();

        assertThat(second.getPlacements()).map(TowerPlacement::getOption)
                .containsExactlyElementsOf(first.getPlacements().stream().map(TowerPlacement::getOption).toList());
    }
}
