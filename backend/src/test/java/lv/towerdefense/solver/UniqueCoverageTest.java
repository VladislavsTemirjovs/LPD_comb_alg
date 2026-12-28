package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteSample;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.evaluation.RouteCoverage;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B4 — S6, the unique spatial path coverage {@code |⋃ C(t)|} over the geometric union P of all routes (decision 46:
 * a set, no penalty for overlap). Multi-route checks; the single-route checks live in DefenseConstraintProviderTest.
 */
class UniqueCoverageTest {

    private final Scenario two = ScenarioLoader.load(getClass().getResourceAsStream("/scenarios/test-two-routes.json"));
    private static final EvaluationWeights S6_ONLY = EvaluationWeights.only(Criterion.S6_UNIQUE_COVERAGE);

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    /** Independent S6: path cells of the union of all routes that some built tower reaches. */
    private static int expected(Scenario s, DefensePlan plan) {
        Set<Position> union = new LinkedHashSet<>();
        s.map().routes().forEach(r -> union.addAll(r.cells()));
        return (int) union.stream().filter(c -> plan.getPlacements().stream().filter(TowerPlacement::isActive)
                .anyMatch(p -> RouteCoverage.covers(p.getOption().getCell().position(), p.getOption().getType().range(), c)))
                .count();
    }

    @Test
    void sharedCellsCountOnceInS6ButInEveryRouteInS2() {
        DefensePlan plan = DefensePlanFactory.fromScenario(two, S6_ONLY);
        Set<Position> union = new HashSet<>();
        int sumOfRoutes = 0;
        for (Route r : two.map().routes()) {
            Set<Position> distinct = new HashSet<>(r.cells());
            union.addAll(distinct);
            sumOfRoutes += distinct.size();
        }
        assertThat(two.map().pathCells()).hasSize(union.size());
        assertThat(sumOfRoutes).as("the routes share cells").isGreaterThan(union.size());
        // an option covering a shared cell: one S6 sample, two S2 route samples
        TowerOption o = plan.getTowerOptions().stream()
                .filter(x -> x.getCoveredRouteSamples().size() > x.getCoveredSamples().size()).findFirst().orElseThrow();
        plan.getPlacements().getFirst().setOption(o);
        assertThat(plan.criterionRaw(Criterion.S6_UNIQUE_COVERAGE)).isEqualTo(o.getCoveredSamples().size());
        assertThat(o.getCoveredRouteSamples().stream().map(RouteSample::sample).distinct().count())
                .isEqualTo(o.getCoveredSamples().size());
    }

    @Test
    void overlappingTowersAddNothingAndScoreMatchesAnIndependentRecount() {
        DefensePlan plan = DefensePlanFactory.fromScenario(two, S6_ONLY);
        var manager = SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1)));
        List<TowerOption> opts = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        Random rnd = new Random(5);
        int paths = two.map().pathCells().size();
        for (int i = 0; i < 300; i++) {
            Set<String> used = new HashSet<>();
            int k = rnd.nextInt(plan.getMaxTowers() + 1);
            int s1 = 0;
            for (int j = 0; j < plan.getPlacements().size(); j++) {
                TowerOption o = TowerOption.EMPTY;
                if (j < k) {
                    do {
                        o = opts.get(rnd.nextInt(opts.size()));
                    } while (!used.add(o.getCell().id()));
                    s1 += o.getRouteCoverage();
                }
                plan.getPlacements().get(j).setOption(o);
            }
            int exp = expected(two, plan);
            assertThat(plan.criterionRaw(Criterion.S6_UNIQUE_COVERAGE)).isEqualTo(exp);
            assertThat(manager.update(plan).softScore()).isEqualTo(exp);
            assertThat(exp).isLessThanOrEqualTo(Math.min(s1, paths));   // union never exceeds the sum or |P|
        }
    }

    @Test
    void boundIsTheUnionReachableByAllOptionsCappedByS1() {
        DefensePlan plan = DefensePlanFactory.fromScenario(two, EvaluationWeights.preset("EQUAL_S1_S7"));
        Set<Integer> union = new HashSet<>();
        plan.getTowerOptions().forEach(o -> union.addAll(o.getCoveredSamples()));
        long bound = plan.getWeights().bounds().of(Criterion.S6_UNIQUE_COVERAGE);
        assertThat(bound).isEqualTo(Math.min(union.size(), plan.getWeights().bounds().of(Criterion.S1_COVERAGE)));
        assertThat(bound).isLessThanOrEqualTo(two.map().pathCells().size());
    }

    @Test
    void solverReachesTheExactS6OptimumOnTwoRoutes() {
        // exhaustive over all 53 082 301 feasible layouts: S6 optimum 21 = every path cell of both routes
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(1_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(two, S6_ONLY));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 21));
        assertThat(two.map().pathCells()).hasSize(21);
    }
}
