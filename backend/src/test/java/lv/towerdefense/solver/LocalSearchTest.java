package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.api.SolutionReport;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A6 acceptance: construction heuristic + Late Acceptance on the XS fixture.
 */
class LocalSearchTest {

    private static final Logger LOG = LoggerFactory.getLogger(LocalSearchTest.class);

    /**
     * Best possible S1 on XS (v2: 41 derived cells, 4 catalog tower types), found by an independent brute-force
     * script, e.g. c4-2/archer, c3-3/cannon, c4-3/cannon, c3-5/archer. (v1 fixture: 40.)
     */
    private static final long XS_OPTIMUM_S1 = 47;
    /** Score of the construction heuristic alone on XS (see ConstructionHeuristicTest). */
    private static final HardSoftScore XS_CONSTRUCTION_SCORE = HardSoftScore.of(0, 38);

    private static DefensePlan xsProblem() {
        return DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"));
    }

    /** solverConfig.xml, but stopped after a fixed number of local search steps, so runs are reproducible. */
    private static SolverConfig stepLimitedConfig(long steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit((int) steps));
    }

    private static DefensePlan solve(SolverConfig config) {
        return SolverFactory.<DefensePlan>create(config).buildSolver().solve(xsProblem());
    }

    private static List<String> layout(DefensePlan plan) {
        return plan.getPlacements().stream().map(p -> p.getOption().getId()).sorted().toList();
    }

    @Test
    void localSearchReachesTheKnownOptimumAndImprovesOnConstruction() {
        DefensePlan constructed = SolverFactory.<DefensePlan>create(ConstructionHeuristicTest.constructionOnlyConfig())
                .buildSolver().solve(xsProblem());
        DefensePlan solved = solve(stepLimitedConfig(2_000));

        LOG.info("XS score before local search (construction): {}, after local search: {}",
                constructed.getScore(), solved.getScore());

        assertThat(constructed.getScore()).isEqualTo(XS_CONSTRUCTION_SCORE);
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().softScore()).isEqualTo(XS_OPTIMUM_S1);
        assertThat(solved.getScore()).isGreaterThan(constructed.getScore());
        assertThat(solved.getTotalPrice()).isLessThanOrEqualTo(solved.getBudget());
        assertThat(solved.getPlacements().stream().filter(TowerPlacement::isActive).map(TowerPlacement::getCellId))
                .doesNotHaveDuplicates();
    }

    @Test
    void s6OnlyReachesFullRouteCoverage() {
        // independent brute force: with 4 towers and budget 300 all 23 path cells can be covered (e.g. c0-0/archer,
        // c4-0/cannon, c0-4/cannon, c5-5/archer) -> S6 optimum = 23
        DefensePlan problem = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"),
                lv.towerdefense.domain.EvaluationWeights.only(lv.towerdefense.domain.Criterion.S6_UNIQUE_COVERAGE));
        SolverConfig config = stepLimitedConfig(2_000).withEnvironmentMode(EnvironmentMode.FULL_ASSERT);
        DefensePlan solved = SolverFactory.<DefensePlan>create(config).buildSolver().solve(problem);

        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 23));
        assertThat(solved.getUniqueRouteCoverage()).isEqualTo(23);
    }

    @Test
    void s7OnlyUsesTheBudgetForSeveralEfficientTowers() {
        // independent brute force: S7 optimum 3727 = four archers (c4-2, c4-3, c3-5, c4-5);
        // the best single tower would give only 1000
        DefensePlan problem = DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"),
                lv.towerdefense.domain.EvaluationWeights.only(lv.towerdefense.domain.Criterion.LEGACY_COST_EFFICIENCY));
        DefensePlan solved = SolverFactory.<DefensePlan>create(stepLimitedConfig(2_000)).buildSolver().solve(problem);

        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 3727));
        assertThat(solved.getActiveTowerCount()).isEqualTo(4);
    }

    @Test
    void changeMoveAloneStaysInTheConstructionLocalOptimum() {
        // Justification for the double ChangeMove in solverConfig.xml: with single ChangeMoves only, Late
        // Acceptance cannot leave 38 (going to 40 needs "cannon -> arrow" plus "EMPTY -> arrow" together).
        SolverConfig config = stepLimitedConfig(2_000);
        LocalSearchPhaseConfig localSearch = (LocalSearchPhaseConfig) config.getPhaseConfigList().get(1);
        localSearch.setMoveSelectorConfig(new ChangeMoveSelectorConfig());

        DefensePlan solved = solve(config);

        assertThat(solved.getScore()).isEqualTo(XS_CONSTRUCTION_SCORE);
    }

    @Test
    void sameSeedAndStepBudgetGiveTheSameResult() {
        DefensePlan first = solve(stepLimitedConfig(1_000));
        DefensePlan second = solve(stepLimitedConfig(1_000));

        assertThat(second.getScore()).isEqualTo(first.getScore());
        assertThat(layout(second)).isEqualTo(layout(first));
    }

    @Test
    void localSearchPassesFullAssert() {
        // FULL_ASSERT recalculates every move's score from scratch and compares it with the incremental score.
        DefensePlan solved = solve(stepLimitedConfig(300).withEnvironmentMode(EnvironmentMode.FULL_ASSERT));

        assertThat(solved.getScore().hardScore()).isZero();
    }

    @Test
    void productionConfigTerminatesWithAFeasibleSolution() {
        // the real time-based termination: 30 s max, stops after 5 s without improvement
        long start = System.nanoTime();
        DefensePlan solved = solve(SolverConfig.createFromXmlResource("solverConfig.xml"));
        long millis = (System.nanoTime() - start) / 1_000_000;

        LOG.info("XS with production termination: {} in {} ms", solved.getScore(), millis);
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().softScore()).isEqualTo(XS_OPTIMUM_S1);
        assertThat(millis).isLessThan(30_000 + 2_000);
    }

    @Test
    void solutionIsReturnedAsJson() {
        DefensePlan solved = solve(stepLimitedConfig(2_000));

        String json = JsonMapper.builder().build().writerWithDefaultPrettyPrinter()
                .writeValueAsString(SolutionReport.from(solved));
        LOG.info("XS solution JSON:\n{}", json);

        JsonNode node = JsonMapper.builder().build().readTree(json);
        assertThat(node.get("scenarioId").asString()).isEqualTo("xs-8x8");
        assertThat(node.get("score").asString()).isEqualTo("0hard/47soft");
        assertThat(node.get("feasible").asBoolean()).isTrue();
        assertThat(node.get("totalPrice").asInt()).isLessThanOrEqualTo(node.get("budget").asInt());
        assertThat(node.get("towers")).hasSize((int) solved.getActiveTowerCount());
        assertThat(node.get("towers").get(0).has("routeCoverage")).isTrue();
        int coverageSum = 0;
        for (JsonNode tower : node.get("towers")) {
            coverageSum += tower.get("routeCoverage").asInt();
        }
        assertThat(coverageSum).isEqualTo(node.get("softScore").asInt());
    }
}
