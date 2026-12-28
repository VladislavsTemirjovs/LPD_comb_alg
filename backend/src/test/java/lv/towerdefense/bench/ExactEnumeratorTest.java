package lv.towerdefense.bench;

import lv.towerdefense.api.ScenarioCatalog;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** D4 — the full enumeration finds the true optimum of the score Timefold optimises. */
class ExactEnumeratorTest {

    private static final Scenario XS = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    @Test
    void findsTheKnownS1OptimumOfXs() {
        DefensePlan p = DefensePlanFactory.fromScenario(XS, EvaluationWeights.only(Criterion.S1_COVERAGE));
        ExactEnumerator.Result r = ExactEnumerator.solve(p, Long.MAX_VALUE);
        assertThat(r.bestSoft()).isEqualTo(47);   // LocalSearchTest.XS_OPTIMUM_S1
        assertThat(InitialSolutions.softScore(p)).isEqualTo(47);   // the plan holds an optimal layout
        assertThat(r.optimalLayouts()).isPositive();
    }

    @Test
    void agreesWithBruteForceOverThePlanScoreForAllNonAdditiveCriteria() {
        // maxTowers 2 keeps the brute force over DefensePlan.criterionPoints small; all eight criteria active
        Scenario two = ScenarioCatalog.withOverrides(XS, 250, 2, null);
        EvaluationWeights w = EvaluationWeights.preset("PROFILE_S1_S8");
        DefensePlan p = DefensePlanFactory.fromScenario(two, w);
        ExactEnumerator.Result r = ExactEnumerator.solve(p, Long.MAX_VALUE);

        DefensePlan q = DefensePlanFactory.fromScenario(two, w);
        List<TowerOption> opts = q.getTowerOptions();
        TowerOption empty = opts.stream().filter(TowerOption::isEmpty).findFirst().orElseThrow();
        List<TowerPlacement> slots = q.getPlacements();
        long best = Long.MIN_VALUE, layouts = 0;
        for (int i = 0; i < opts.size(); i++) {
            for (int j = i; j < opts.size(); j++) {
                TowerOption a = opts.get(i), b = opts.get(j);
                boolean sameCell = !a.isEmpty() && !b.isEmpty() && a.getCell().id().equals(b.getCell().id());
                if (sameCell || a.getPrice() + b.getPrice() > two.budget()) {   // i == j non-empty is a same cell
                    continue;
                }
                slots.get(0).setOption(a);
                slots.get(1).setOption(b);
                best = Math.max(best, InitialSolutions.softScore(q));
                layouts++;
            }
        }
        assertThat(r.bestSoft()).isEqualTo(best);
        assertThat(layouts).isEqualTo(r.layouts());   // every feasible set of ≤ 2 towers exactly once
    }

    @Test
    void optimumIsFeasibleAndAtLeastAsGoodAsAnyHeuristic() {
        EvaluationWeights w = EvaluationWeights.preset("PROFILE_S1_S8");
        DefensePlan p = DefensePlanFactory.fromScenario(XS, w);
        ExactEnumerator.Result r = ExactEnumerator.solve(p, Long.MAX_VALUE);
        Set<String> cells = new HashSet<>();
        r.best().forEach(o -> assertThat(cells.add(o.getCell().id())).isTrue());
        assertThat(r.best().stream().mapToInt(TowerOption::getPrice).sum()).isLessThanOrEqualTo(XS.budget());
        assertThat(r.best().size()).isLessThanOrEqualTo(XS.maxTowers());

        DefensePlan g = DefensePlanFactory.fromScenario(XS, w);
        InitialSolutions.greedy(g);
        assertThat(r.bestSoft()).isGreaterThanOrEqualTo(InitialSolutions.softScore(g));
        var ts = BenchmarkRunner.run(XS, new BenchmarkRunner.Run("t", "PROFILE_S1_S8", w, "moves", 3_000,
                "TABU_SEARCH", "CH", 1));
        assertThat(r.bestSoft()).isGreaterThanOrEqualTo(ts.soft());
    }

    @Test
    void refusesInstancesAboveTheLayoutLimit() {
        DefensePlan p = DefensePlanFactory.fromScenario(XS, EvaluationWeights.only(Criterion.S1_COVERAGE));
        assertThatThrownBy(() -> ExactEnumerator.solve(p, 1_000)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("too large");
    }
}
