package lv.towerdefense.solver;

import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** C3 — the four local search variants share everything but acceptor and forager, and all of them solve XS. */
class AlgorithmTest {

    private static DefensePlan solve(Algorithm a, EvaluationWeights w, long moves) {
        SolverConfig c = a.config(w.mode()).withTerminationConfig(new TerminationConfig().withMoveCountLimit(moves));
        return SolverFactory.<DefensePlan>create(c).buildSolver()
                .solve(DefensePlanFactory.fromScenario(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"), w));
    }

    @ParameterizedTest
    @EnumSource(Algorithm.class)
    void everyAlgorithmReachesTheXsS1Optimum(Algorithm a) {
        // S1 alone on XS: exact optimum 47 (LocalSearchTest); the landscape is easy enough for all four
        DefensePlan solved = solve(a, EvaluationWeights.only(Criterion.S1_COVERAGE), 30_000);
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().softScore()).isEqualTo(47);
    }

    @ParameterizedTest
    @EnumSource(Algorithm.class)
    void everyAlgorithmFindsAFeasibleNormalisedLayout(Algorithm a) {
        DefensePlan solved = solve(a, EvaluationWeights.preset("PROFILE_S1_S7"), 20_000);
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().softScore()).isPositive();
    }

    @Test
    void onlyTheAcceptorAndForagerDiffer() {
        SolverConfig la = Algorithm.LATE_ACCEPTANCE.config(EvaluationWeights.Mode.NORMALIZED);
        for (Algorithm a : Algorithm.values()) {
            SolverConfig c = a.config(EvaluationWeights.Mode.NORMALIZED);
            assertThat(c.getRandomSeed()).isEqualTo(la.getRandomSeed());
            assertThat(c.getPhaseConfigList()).hasSize(2);
            assertThat(c.getPhaseConfigList().get(0)).usingRecursiveComparison()
                    .isEqualTo(la.getPhaseConfigList().get(0));
            LocalSearchPhaseConfig ls = (LocalSearchPhaseConfig) c.getPhaseConfigList().get(1);
            LocalSearchPhaseConfig base = (LocalSearchPhaseConfig) la.getPhaseConfigList().get(1);
            assertThat(ls.getMoveSelectorConfig()).usingRecursiveComparison().isEqualTo(base.getMoveSelectorConfig());
        }
        LocalSearchPhaseConfig sa = (LocalSearchPhaseConfig) Algorithm.SIMULATED_ANNEALING
                .config(EvaluationWeights.Mode.NORMALIZED).getPhaseConfigList().get(1);
        assertThat(sa.getAcceptorConfig().getSimulatedAnnealingStartingTemperature()).isEqualTo("0hard/1000soft");
        LocalSearchPhaseConfig ts = (LocalSearchPhaseConfig) Algorithm.TABU_SEARCH
                .config(EvaluationWeights.Mode.RAW).getPhaseConfigList().get(1);
        assertThat(ts.getAcceptorConfig().getValueTabuSize()).isEqualTo(7);
        assertThat(ts.getForagerConfig().getAcceptedCountLimit()).isEqualTo(1000);
    }

    @Test
    void parse() {
        assertThat(Algorithm.parse(null)).isEqualTo(Algorithm.LATE_ACCEPTANCE);
        assertThat(Algorithm.parse("tabu_search")).isEqualTo(Algorithm.TABU_SEARCH);
        assertThatThrownBy(() -> Algorithm.parse("GENETIC")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("HILL_CLIMBING");
    }

    @Test
    void autoPicksTabuSearchUpTo400CellsAndSimulatedAnnealingAbove() {
        assertThat(Algorithm.forMapSize(8, 8)).isEqualTo(Algorithm.TABU_SEARCH);
        assertThat(Algorithm.forMapSize(16, 16)).isEqualTo(Algorithm.TABU_SEARCH);
        assertThat(Algorithm.forMapSize(20, 20)).isEqualTo(Algorithm.TABU_SEARCH);
        assertThat(Algorithm.forMapSize(21, 20)).isEqualTo(Algorithm.SIMULATED_ANNEALING);
        assertThat(Algorithm.forMapSize(24, 24)).isEqualTo(Algorithm.SIMULATED_ANNEALING);
        assertThat(Algorithm.resolve(null, 32, 32)).isEqualTo(Algorithm.SIMULATED_ANNEALING);
        assertThat(Algorithm.resolve(" auto ", 12, 12)).isEqualTo(Algorithm.TABU_SEARCH);
        assertThat(Algorithm.resolve("late_acceptance", 32, 32)).isEqualTo(Algorithm.LATE_ACCEPTANCE);
        assertThatThrownBy(() -> Algorithm.resolve("GENETIC", 8, 8)).hasMessageContaining("AUTO");
    }
}
