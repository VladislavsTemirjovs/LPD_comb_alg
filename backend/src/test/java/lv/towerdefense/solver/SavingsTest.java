package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B5 — S7 savings share {@code (budget − spent) / budget} (ppm), a small economy bonus (decision 47), and the
 * empty-layout exploit it creates if its weight is not small.
 */
class SavingsTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
    private static final EvaluationWeights S7_ONLY = EvaluationWeights.only(Criterion.S7_SAVINGS);

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    private static HardSoftScore score(DefensePlan plan) {
        return SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1))).update(plan);
    }

    private static TowerOption option(DefensePlan plan, String id) {
        return plan.getTowerOptions().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    @Test
    void savingsShareIsRoundedHalfUpAndZeroWithoutBudgetOrWhenOverspent() {
        assertThat(DefensePlan.savingsPpm(0, 300)).isEqualTo(1_000_000);
        assertThat(DefensePlan.savingsPpm(100, 300)).isEqualTo(666_667);
        assertThat(DefensePlan.savingsPpm(200, 300)).isEqualTo(333_333);
        assertThat(DefensePlan.savingsPpm(300, 300)).isZero();
        assertThat(DefensePlan.savingsPpm(350, 300)).isZero();   // infeasible: no bonus
        assertThat(DefensePlan.savingsPpm(0, 0)).isZero();       // nothing to save
    }

    @Test
    void emptyLayoutGetsTheFullBonusAndScoreMatchesThePlan() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, S7_ONLY);
        plan.getPlacements().forEach(p -> p.setOption(TowerOption.EMPTY));
        assertThat(score(plan)).isEqualTo(HardSoftScore.of(0, 1_000_000));
        // unassigned slots (construction heuristic start) count as empty too
        plan.getPlacements().forEach(p -> p.setOption(null));
        assertThat(score(plan)).isEqualTo(HardSoftScore.of(0, 1_000_000));
        Random rnd = new Random(3);
        List<TowerOption> opts = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        var manager = SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1)));
        for (int i = 0; i < 200; i++) {
            Set<String> used = new HashSet<>();
            int k = rnd.nextInt(plan.getMaxTowers() + 1);
            int spent = 0;
            for (int j = 0; j < plan.getPlacements().size(); j++) {
                TowerOption o = TowerOption.EMPTY;
                if (j < k) {
                    do {
                        o = opts.get(rnd.nextInt(opts.size()));
                    } while (!used.add(o.getCell().id()));
                    spent += o.getPrice();
                }
                plan.getPlacements().get(j).setOption(o);
            }
            HardSoftScore s = manager.update(plan);
            assertThat(s.softScore()).isEqualTo(DefensePlan.savingsPpm(spent, xs.budget()));
            assertThat(plan.criterionRaw(Criterion.S7_SAVINGS)).isEqualTo(s.softScore());
        }
    }

    @Test
    void zeroBudgetGivesNoBonus() {
        Scenario broke = new Scenario(xs.id(), xs.name(), xs.map(), xs.towerTypes(), 0, xs.maxTowers(), xs.targeting(),
                xs.rules(), xs.routeAssignment());
        DefensePlan plan = DefensePlanFactory.fromScenario(broke, S7_ONLY);
        plan.getPlacements().forEach(p -> p.setOption(TowerOption.EMPTY));
        assertThat(score(plan)).isEqualTo(HardSoftScore.ZERO);
        assertThat(plan.getWeights().bounds().of(Criterion.S7_SAVINGS)).isZero();   // normalisation bound 0 too
    }

    @Test
    void savingsAloneIsTheEmptyLayoutExploitSoItsWeightMustStaySmall() {
        // S7 alone: building nothing is optimal (exhaustive: 1 000 000, empty layout)
        DefensePlan alone = SolverFactory.<DefensePlan>create(config(500)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, S7_ONLY));
        assertThat(alone.getScore()).isEqualTo(HardSoftScore.of(0, 1_000_000));
        assertThat(alone.getActiveTowerCount()).isZero();
        // equal weights S1–S7: the empty layout is worth only the S7 share SCALE/7 = 142 857, far below the exact
        // optimum 780 897, and the solver builds towers
        DefensePlan eq = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7"));
        eq.getPlacements().forEach(p -> p.setOption(TowerOption.EMPTY));
        assertThat(score(eq)).isEqualTo(HardSoftScore.of(0, 142_857));
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7")));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 780_897));
        assertThat(solved.getActiveTowerCount()).isEqualTo(4);
    }

    @Test
    void s7RewardsSpendingLessAmongOtherwiseEqualLayouts() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.normalized(
                Map.of(Criterion.S1_COVERAGE, 9, Criterion.S7_SAVINGS, 1)));
        plan.getPlacements().getFirst().setOption(option(plan, "c3-3/archer"));
        long archer = score(plan).softScore();
        plan.getPlacements().getFirst().setOption(option(plan, "c3-3/magic"));
        long magic = score(plan).softScore();
        // same cell, same range 2.5 -> same S1; archer is cheaper (50 vs 90) -> higher S7
        assertThat(option(plan, "c3-3/archer").getRouteCoverage()).isEqualTo(option(plan, "c3-3/magic").getRouteCoverage());
        assertThat(archer).isGreaterThan(magic);
    }

    @Test
    void incrementalScoreMatchesFullRecalculationWithSavings() {
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(100).withEnvironmentMode(EnvironmentMode.FULL_ASSERT))
                .buildSolver().solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.normalized(
                        Map.of(Criterion.S1_COVERAGE, 1, Criterion.S7_SAVINGS, 1))));
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getPlacements().stream().filter(TowerPlacement::isActive).count()).isPositive();
    }
}
