package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.api.SolutionReport;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.SynergyPair;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.evaluation.PairTable;
import lv.towerdefense.evaluation.PairTableCache;
import lv.towerdefense.evaluation.WaveTableCache;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.WaveEffectiveness;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B8b — S8 in the score (pair constraint, normalisation U_S8, explanation) and SynergyMove. Exact optima quoted below
 * come from an exhaustive enumeration of all 12 037 765 feasible XS layouts outside Timefold.
 */
class SynergyTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
    private static final EvaluationWeights S8_ONLY = EvaluationWeights.only(Criterion.S8_SYNERGY);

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

    private static DefensePlan withLayout(DefensePlan plan, List<String> ids) {
        for (int i = 0; i < plan.getPlacements().size(); i++) {
            plan.getPlacements().get(i).setOption(i < ids.size() ? option(plan, ids.get(i)) : TowerOption.EMPTY);
        }
        return plan;
    }

    private PairTable sparseTable(DefensePlan plan) {
        var waves = WaveTableCache.get(xs, plan.getTowerOptions(), WaveEffectiveness.INITIAL, null).table();
        return PairTableCache.get(xs, plan.getTowerOptions(), waves, WaveEffectiveness.INITIAL, false, null).table();
    }

    private static List<String> active(DefensePlan plan) {
        return plan.getPlacements().stream().filter(TowerPlacement::isActive).map(p -> p.getOption().getId()).toList();
    }

    @Test
    void pairValuesAreAttachedSymmetricallyAndOnlyWhenS8HasWeight() {
        DefensePlan without = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7"));
        assertThat(without.getPairTableInfo()).isNull();
        assertThat(without.getSynergyPairs()).isEmpty();
        assertThat(without.getTowerOptions()).allMatch(o -> o.getPairSynergy().isEmpty());

        DefensePlan plan = DefensePlanFactory.fromScenario(xs, S8_ONLY);
        assertThat(plan.getPairTableInfo()).isNotNull();
        assertThat(plan.getPairTableInfo().signature()).isEqualTo(sparseTable(plan).signature());
        TowerOption a = option(plan, "c6-7/archer"), b = option(plan, "c7-7/cannon");
        int s8 = sparseTable(plan).s8ByKey().get("c6-7/archer|c7-7/cannon");
        assertThat(a.pairSynergyPpm(b)).isEqualTo(s8).isEqualTo(b.pairSynergyPpm(a)).isPositive();
        // not a candidate pair (far apart, no overlap, not sequential) -> 0
        assertThat(option(plan, "c0-0/archer").pairSynergyPpm(option(plan, "c7-7/cannon"))).isZero();
        // synergy pairs: positive only, best first, deterministic order
        List<SynergyPair> pairs = plan.getSynergyPairs();
        assertThat(pairs).isNotEmpty().allMatch(p -> p.s8Ppm() > 0);
        assertThat(pairs).isSortedAccordingTo(Comparator.comparingInt(SynergyPair::s8Ppm).reversed()
                .thenComparing(SynergyPair::a).thenComparing(SynergyPair::b));
        assertThat(pairs.getFirst().s8Ppm()).isEqualTo(sparseTable(plan).pairs().stream()
                .mapToInt(PairTable.Pair::s8Ppm).max().orElseThrow());
    }

    @Test
    void s8NeedsGameRules() {
        Scenario noRules = new Scenario(xs.id(), xs.name(), xs.map(), xs.towerTypes(), xs.budget(), xs.maxTowers(),
                xs.targeting(), null, xs.routeAssignment());
        assertThatThrownBy(() -> DefensePlanFactory.fromScenario(noRules, S8_ONLY))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("rules");
    }

    @Test
    void boundIsTheSumOfTheBestPositivePairsForMaxTowersChoose2() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED"));
        long expected = sparseTable(plan).pairs().stream().mapToInt(PairTable.Pair::s8Ppm).filter(v -> v > 0)
                .boxed().sorted(Comparator.reverseOrder()).limit(6).mapToLong(Integer::longValue).sum();
        assertThat(plan.getWeights().bounds().of(Criterion.S8_SYNERGY)).isEqualTo(expected).isPositive();
    }

    @Test
    void scoreIsTheSumOverActivePairsIncludingNegativeOnes() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, S8_ONLY);
        List<String> ids = List.of("c1-3/cannon", "c2-3/cannon", "c3-5/archer", "c5-5/archer");
        withLayout(plan, ids);
        long expected = 0;
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                expected += option(plan, ids.get(i)).pairSynergyPpm(option(plan, ids.get(j)));
            }
        }
        assertThat(score(plan)).isEqualTo(HardSoftScore.of(0, expected));
        assertThat(plan.criterionRaw(Criterion.S8_SYNERGY)).isEqualTo(expected);
        // two neighbouring cannons are redundant: the pair alone has a negative score
        withLayout(plan, List.of("c1-3/cannon", "c2-3/cannon"));
        assertThat(score(plan).softScore()).isNegative();
        // a single tower and the empty layout have no pair
        withLayout(plan, List.of("c1-3/cannon"));
        assertThat(score(plan)).isEqualTo(HardSoftScore.ZERO);
    }

    @Test
    void explanationAddsUpToTheSoftScoreWithS8() {
        DefensePlan plan = withLayout(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED")),
                List.of("c1-3/cannon", "c2-3/cannon", "c6-7/archer", "c7-7/cannon"));
        HardSoftScore s = score(plan);
        SolutionReport report = SolutionReport.from(plan);
        assertThat(report.criteria().stream().mapToLong(SolutionReport.CriterionScore::points).sum())
                .isEqualTo(s.softScore());
        assertThat(report.criteria()).anyMatch(c -> c.criterion().equals("S8_SYNERGY") && c.points() != 0);
        // pair detail: non-zero pairs of built towers, summing to S8's raw value; provenance of the pair table
        assertThat(report.pairs()).isNotEmpty().allMatch(p -> p.s8Ppm() != 0);
        assertThat(report.pairs().stream().mapToLong(SolutionReport.PairSynergy::s8Ppm).sum())
                .isEqualTo(plan.criterionRaw(Criterion.S8_SYNERGY));
        assertThat(report.pairs()).anyMatch(p -> p.a().equals("c1-3/cannon") && p.b().equals("c2-3/cannon")
                && p.s8Ppm() < 0);
        assertThat(report.pairTable().signature()).hasSize(64);
        assertThat(SolutionReport.from(DefensePlanFactory.fromScenario(xs)).pairs()).isEmpty();
    }

    @Test
    void solverReachesTheExactS8OnlyOptimum() {
        // exhaustive (sparse candidates): S8 alone 1 248 518 = c0-7/magic, c5-7/archer, c6-7/archer, c7-7/cannon;
        // in the battle this layout completes only 27 waves (EQUAL_IMPLEMENTED optimum: 40)
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, S8_ONLY));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 1_248_518));
        assertThat(active(solved)).containsExactlyInAnyOrder("c0-7/magic", "c5-7/archer", "c6-7/archer", "c7-7/cannon");
    }

    @Test
    void equalImplementedS1ToS8OptimumKeepsTheS1ToS7Layout() {
        // exhaustive: EQUAL_IMPLEMENTED (S1–S8) 650 143, same layout as the EQUAL_S1_S7 optimum (780 897); the same
        // value with the full pair table
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED")));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 650_143));
        assertThat(active(solved)).containsExactlyInAnyOrder("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer");
    }

    @Test
    void incrementalScoreMatchesFullRecalculationWithS8AndSynergyMove() {
        // a move budget, not a step budget: near the optimum Late Acceptance evaluates ~1 000 moves per step, and
        // FULL_ASSERT rebuilds the whole score for each of them
        SolverConfig c = config(1_000_000).withEnvironmentMode(EnvironmentMode.FULL_ASSERT);
        c.getTerminationConfig().setMoveCountLimit(4_000L);
        DefensePlan solved = SolverFactory.<DefensePlan>create(c)
                .buildSolver().solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_IMPLEMENTED")));
        assertThat(solved.getScore().hardScore()).isZero();
    }

    @Test
    void synergyMoveAloneBuildsPairsFromAnEmptyLayout() {
        // with S8 only, single towers are worth 0, so FIRST_FIT leaves every slot EMPTY; only SynergyMove adds towers
        // same phases, acceptor and forager as solverConfig.xml; only the neighbourhood is replaced
        SolverConfig onlySynergy = config(1_000_000).withEnvironmentMode(EnvironmentMode.FULL_ASSERT);
        onlySynergy.getTerminationConfig().setMoveCountLimit(2_000L);
        ((LocalSearchPhaseConfig) onlySynergy.getPhaseConfigList().get(1)).setMoveSelectorConfig(
                new MoveIteratorFactoryConfig().withMoveIteratorFactoryClass(SynergyMoveFactory.class)
                        .withMoveIteratorFactoryCustomProperties(Map.of("topPairs", "10")));
        DefensePlan solved = SolverFactory.<DefensePlan>create(onlySynergy).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, S8_ONLY));
        assertThat(solved.getScore().hardScore()).isZero();
        assertThat(solved.getScore().softScore()).isGreaterThanOrEqualTo(solved.getSynergyPairs().getFirst().s8Ppm());
        assertThat(active(solved)).hasSizeGreaterThanOrEqualTo(2);
    }

    @Test
    void moveBuildRulesSameCellThenEmptyThenRandom() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, S8_ONLY);
        TowerOption archer = option(plan, "c6-7/archer"), cannon = option(plan, "c7-7/cannon");
        TowerOption[] pair = {archer, cannon};
        Random rnd = new Random(1);
        // the cannon's cell holds a magic tower and one slot is empty: magic is replaced in place, archer goes empty
        withLayout(plan, List.of("c7-7/magic", "c2-3/archer", "c4-3/archer"));
        SynergyMove m = SynergyMoveFactory.build(plan.getPlacements(), pair, rnd);
        assertThat(m.values()).containsExactly(archer, cannon);
        assertThat(m.slots().get(0).getId()).isEqualTo("slot-3");
        assertThat(m.slots().get(1).getId()).isEqualTo("slot-0");
        assertThat(SynergyMoveFactory.feasibleAfter(plan, m)).isTrue();
        // one tower already built: only the other one moves, never into the partner's slot
        withLayout(plan, List.of("c6-7/archer", "c2-3/cannon", "c4-3/cannon", "c3-5/archer"));
        for (int i = 0; i < 50; i++) {
            SynergyMove k = SynergyMoveFactory.build(plan.getPlacements(), pair, rnd);
            assertThat(k.values()).containsExactly(cannon);
            assertThat(k.slots().getFirst().getId()).isNotEqualTo("slot-0");
        }
        // both built: no move for this pair
        withLayout(plan, List.of("c6-7/archer", "c7-7/cannon"));
        assertThat(SynergyMoveFactory.build(plan.getPlacements(), pair, rnd)).isNull();
    }

    @Test
    void drawPrefersFeasibleMovesAndRespectsTopK() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, S8_ONLY);
        assertThat(SynergyMoveFactory.candidates(plan, 5)).hasSize(5);
        assertThat(SynergyMoveFactory.candidates(plan, 100)).hasSize(Math.min(100, plan.getSynergyPairs().size()));
        assertThat(SynergyMoveFactory.candidates(DefensePlanFactory.fromScenario(xs), 100)).isEmpty();
        var pool = SynergyMoveFactory.candidates(plan, 100);
        withLayout(plan, List.of("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer"));
        Random rnd = new Random(7);
        int feasible = 0;
        List<String> seen = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            SynergyMove m = SynergyMoveFactory.draw(plan, pool, rnd);
            if (SynergyMoveFactory.feasibleAfter(plan, m)) {
                feasible++;
            }
            seen.add(m.values().getFirst().getId());
        }
        assertThat(feasible).isEqualTo(200);
        assertThat(seen.stream().distinct().count()).isGreaterThan(5);   // random among the candidates
    }
}
