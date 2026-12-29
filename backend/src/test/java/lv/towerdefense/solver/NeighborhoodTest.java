package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.heuristic.selector.move.MoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.CartesianProductMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.generic.ChangeMoveSelectorConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** P1-N1 / P1-N2 — neighbourhood variants and the {@link NearbyMove}. */
class NeighborhoodTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static List<MoveSelectorConfig> moves(SolverConfig c) {
        LocalSearchPhaseConfig ls = (LocalSearchPhaseConfig) c.getPhaseConfigList().get(1);
        return ((UnionMoveSelectorConfig) ls.getMoveSelectorConfig()).getMoveSelectorList();
    }

    private static Class<?> factory(MoveSelectorConfig m) {
        return m instanceof MoveIteratorFactoryConfig f ? f.getMoveIteratorFactoryClass() : m.getClass();
    }

    private static SolverConfig base() {
        return SolverConfig.createFromXmlResource("solverConfig.xml");
    }

    @Test
    void variantsChangeOnlyTheLocalSearchMoveSet() {
        assertThat(moves(Neighborhood.FULL.apply(base())).stream().map(NeighborhoodTest::factory)).containsExactly(
                ChangeMoveSelectorConfig.class, CartesianProductMoveSelectorConfig.class, SynergyMoveFactory.class);
        assertThat(moves(Neighborhood.NO_SYNERGY.apply(base())).stream().map(NeighborhoodTest::factory))
                .containsExactly(ChangeMoveSelectorConfig.class, CartesianProductMoveSelectorConfig.class);
        assertThat(moves(Neighborhood.NEARBY.apply(base())).stream().map(NeighborhoodTest::factory)).containsExactly(
                ChangeMoveSelectorConfig.class, CartesianProductMoveSelectorConfig.class, SynergyMoveFactory.class,
                NearbyMoveFactory.class);
        assertThat(moves(Neighborhood.CHANGE_ONLY.apply(base())).stream().map(NeighborhoodTest::factory))
                .containsExactly(ChangeMoveSelectorConfig.class);
        // every algorithm keeps its acceptor
        SolverConfig ts = Neighborhood.NO_SYNERGY.apply(Algorithm.TABU_SEARCH.config(EvaluationWeights.Mode.NORMALIZED));
        assertThat(((LocalSearchPhaseConfig) ts.getPhaseConfigList().get(1)).getAcceptorConfig().getValueTabuSize())
                .isEqualTo(Algorithm.VALUE_TABU_SIZE);
        assertThat(Neighborhood.parse(null)).isEqualTo(Neighborhood.FULL);
        assertThat(Neighborhood.parse("no_synergy")).isEqualTo(Neighborhood.NO_SYNERGY);
        assertThatThrownBy(() -> Neighborhood.parse("x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void neighboursAreTheOtherOptionsWithinTheChebyshevRadius() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        var near = NearbyMoveFactory.neighbours(plan.getTowerOptions(), 1);
        assertThat(near).doesNotContainKey(TowerOption.EMPTY);
        for (var e : near.entrySet()) {
            TowerOption o = e.getKey();
            assertThat(e.getValue()).doesNotContain(o).allSatisfy(n -> {
                assertThat(Math.abs(n.getCell().x() - o.getCell().x())).isLessThanOrEqualTo(1);
                assertThat(Math.abs(n.getCell().y() - o.getCell().y())).isLessThanOrEqualTo(1);
            });
            long expected = plan.getTowerOptions().stream().filter(n -> !n.isEmpty() && n != o
                    && Math.abs(n.getCell().x() - o.getCell().x()) <= 1
                    && Math.abs(n.getCell().y() - o.getCell().y()) <= 1).count();
            assertThat(e.getValue()).hasSize((int) expected);
            // the other 3 types on the same cell are always neighbours
            assertThat(e.getValue().stream().filter(n -> n.getCell().equals(o.getCell()))).hasSize(3);
        }
        assertThatThrownBy(() -> new NearbyMoveFactory().setRadius(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void drawMovesOneBuiltTowerToANearbyFreeCellWithinBudget() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        var near = NearbyMoveFactory.neighbours(plan.getTowerOptions(), 2);
        plan.getPlacements().forEach(p -> p.setOption(TowerOption.EMPTY));
        assertThat(NearbyMoveFactory.draw(plan, near, new Random(1))).isNull();   // nothing built, nothing to move
        List<TowerOption> built = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        plan.getPlacements().get(0).setOption(built.get(0));
        plan.getPlacements().get(1).setOption(built.get(built.size() - 1));
        Random rnd = new Random(7);
        int feasible = 0;
        for (int i = 0; i < 200; i++) {
            NearbyMove m = NearbyMoveFactory.draw(plan, near, rnd);
            assertThat(m.slot().isActive()).isTrue();
            assertThat(near.get(m.slot().getOption())).contains(m.value());
            feasible += NearbyMoveFactory.feasibleAfter(plan, m) ? 1 : 0;
        }
        assertThat(feasible).isEqualTo(200);
    }

    @Test
    void nearbyAndNoSynergyRunsAreIncrementallyCorrectAndReachTheXsOptimum() {
        for (Neighborhood nb : List.of(Neighborhood.NEARBY, Neighborhood.NO_SYNERGY)) {
            SolverConfig check = nb.apply(base()).withEnvironmentMode(EnvironmentMode.FULL_ASSERT)
                    .withTerminationConfig(new TerminationConfig().withMoveCountLimit(3_000L));
            DefensePlan checked = SolverFactory.<DefensePlan>create(check).buildSolver()
                    .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED")));
            assertThat(checked.getScore().hardScore()).as(nb.name()).isZero();

            // exhaustive optimum of EQUAL_IMPLEMENTED on XS: 650 143 (see SynergyTest)
            SolverConfig c = nb.apply(base()).withTerminationConfig(new TerminationConfig().withStepCountLimit(2_000));
            DefensePlan a = SolverFactory.<DefensePlan>create(c).buildSolver()
                    .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED")));
            assertThat(a.getScore()).as(nb.name()).isEqualTo(HardSoftScore.of(0, 650_143));
        }
    }

    @Test
    void benchmarkRunsWithADifferentMoveSetAreReproducible() {
        var w = EvaluationWeights.preset("PROFILE_S1_S8");
        for (Neighborhood nb : Neighborhood.values()) {
            var r = new lv.towerdefense.bench.BenchmarkRunner.Run("t", "PROFILE_S1_S8", w, "moves", 3_000,
                    "LATE_ACCEPTANCE", "RANDOM", 2, nb);
            var a = lv.towerdefense.bench.BenchmarkRunner.run(xs, r);
            var b = lv.towerdefense.bench.BenchmarkRunner.run(xs, r);
            assertThat(a.soft()).as(nb.name()).isEqualTo(b.soft());
            assertThat(a.layout()).as(nb.name()).isEqualTo(b.layout());
            assertThat(a.hard()).as(nb.name()).isZero();
        }
        assertThat(new lv.towerdefense.bench.BenchmarkRunner.Run("t", "x", w, "moves", 1, "LATE_ACCEPTANCE", "CH", 0)
                .neighborhood()).isEqualTo(Neighborhood.FULL);
    }

    @Test
    void movesNeverTouchAnEmptySlot() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        var near = NearbyMoveFactory.neighbours(plan.getTowerOptions(), 2);
        List<TowerOption> built = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        plan.getPlacements().forEach(p -> p.setOption(TowerOption.EMPTY));
        TowerPlacement only = plan.getPlacements().get(2);
        only.setOption(built.get(built.size() / 2));
        Random rnd = new Random(3);
        for (int i = 0; i < 50; i++) {
            assertThat(NearbyMoveFactory.draw(plan, near, rnd).slot()).isSameAs(only);
        }
    }
}
