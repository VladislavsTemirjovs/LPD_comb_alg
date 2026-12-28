package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.api.SolutionReport;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteSample;
import lv.towerdefense.domain.RouteSamples;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.evaluation.PathSamples;
import lv.towerdefense.evaluation.RouteCoverage;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B1 — S2, the coverage share of the weakest-covered route {@code min_r |P_r ∩ ∪C(t)| / |P_r|} (ppm).
 * The exact optima quoted below come from an exhaustive enumeration of all feasible layouts outside Timefold
 * (XS 12 037 765 layouts, two-route scenario 53 082 301 layouts).
 */
class WeakestRouteTest {

    private final Scenario two = ScenarioLoader.load(getClass().getResourceAsStream("/scenarios/test-two-routes.json"));
    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static final EvaluationWeights S2_ONLY = EvaluationWeights.only(Criterion.S2_WEAKEST_ROUTE);
    /** EQUAL_IMPLEMENTED as of B1 (S1, S2, S3, S6, S7); fixed here because the preset grows with later steps. */
    private static final EvaluationWeights B1 = EvaluationWeights.normalized(Map.of(Criterion.S1_COVERAGE, 1,
            Criterion.S2_WEAKEST_ROUTE, 1, Criterion.S3_ANGLE, 1, Criterion.S6_UNIQUE_COVERAGE, 1,
            Criterion.LEGACY_COST_EFFICIENCY, 1));

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    private static DefensePlan solve(DefensePlan problem, SolverConfig config) {
        return SolverFactory.<DefensePlan>create(config).buildSolver().solve(problem);
    }

    /** Score of the plan's current layout, recalculated by Timefold from scratch. */
    private static HardSoftScore score(DefensePlan plan) {
        return SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1))).update(plan);
    }

    private static TowerOption option(DefensePlan plan, String id) {
        return plan.getTowerOptions().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    private static DefensePlan withLayout(DefensePlan plan, List<String> optionIds) {
        for (int i = 0; i < plan.getPlacements().size(); i++) {
            plan.getPlacements().get(i).setOption(i < optionIds.size() ? option(plan, optionIds.get(i)) : TowerOption.EMPTY);
        }
        return plan;
    }

    /** Independent S2: per route its distinct cells, covered if any built tower reaches the cell centre. */
    private static int expectedPpm(Scenario s, DefensePlan plan) {
        long best = Long.MAX_VALUE;
        for (Route r : s.map().routes()) {
            Set<Position> cells = new LinkedHashSet<>(r.cells());
            long covered = cells.stream().filter(c -> plan.getPlacements().stream().filter(TowerPlacement::isActive)
                    .anyMatch(p -> RouteCoverage.covers(p.getOption().getCell().position(),
                            p.getOption().getType().range(), c))).count();
            best = Math.min(best, Math.round(1_000_000.0 * covered / cells.size()));
        }
        return (int) best;
    }

    /** Random layout of 0..maxTowers towers on distinct cells (budget ignored: S2 is defined for any layout). */
    private static void randomLayout(DefensePlan plan, Random rnd) {
        List<TowerOption> opts = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        Set<String> used = new HashSet<>();
        int k = rnd.nextInt(plan.getMaxTowers() + 1);
        for (int i = 0; i < plan.getPlacements().size(); i++) {
            TowerOption o = TowerOption.EMPTY;
            if (i < k) {
                do {
                    o = opts.get(rnd.nextInt(opts.size()));
                } while (!used.add(o.getCell().id()));
            }
            plan.getPlacements().get(i).setOption(o);
        }
    }

    @Test
    void ppmIsTheShareRoundedHalfUpAndValidated() {
        RouteSamples r3 = new RouteSamples(0, "r", 3);
        assertThat(r3.ppm(0)).isZero();
        assertThat(r3.ppm(1)).isEqualTo(333_333);
        assertThat(r3.ppm(2)).isEqualTo(666_667);
        assertThat(r3.ppm(3)).isEqualTo(1_000_000);
        assertThat(new RouteSamples(0, "r", 8).ppm(1)).isEqualTo(125_000);
        assertThat(new RouteSamples(0, "r", 2_000_000).ppm(1)).isEqualTo(1);   // 0.5 ppm rounds up
        assertThatThrownBy(() -> r3.ppm(4)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> r3.ppm(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RouteSamples(0, "empty", 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sampleSetsCountARepeatedCellOnceAndASharedCellInEveryRoute() {
        // route a revisits (1,0); route b shares (1,0) with a
        Route a = new Route("a", List.of(new Position(0, 0), new Position(1, 0), new Position(2, 0), new Position(1, 0)));
        Route b = new Route("b", List.of(new Position(1, 2), new Position(1, 1), new Position(1, 0)));
        PathSamples ps = PathSamples.of(new GameMap(3, 3, List.of(), List.of(a, b), List.of()));
        assertThat(ps.routes()).extracting(RouteSamples::routeId, RouteSamples::size)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("a", 3), org.assertj.core.groups.Tuple.tuple("b", 3));
        int shared = ps.cells().indexOf(new Position(1, 0));
        assertThat(ps.routeSamples(List.of(shared))).extracting(s -> s.route().routeId())
                .containsExactly("a", "b");
        int onlyA = ps.cells().indexOf(new Position(0, 0));
        assertThat(ps.routeSamples(List.of(onlyA))).extracting(s -> s.route().routeId()).containsExactly("a");
    }

    @Test
    void emptyLayoutAndAnUncoveredRouteScoreZero() {
        DefensePlan plan = withLayout(DefensePlanFactory.fromScenario(two, S2_ONLY), List.of());
        assertThat(score(plan)).isEqualTo(HardSoftScore.ZERO);
        assertThat(plan.criterionRaw(Criterion.S2_WEAKEST_ROUTE)).isZero();
        // a tower that reaches only one of the two routes: the other route has share 0, so S2 = 0
        TowerOption oneRoute = plan.getTowerOptions().stream().filter(o -> !o.isEmpty())
                .filter(o -> !o.getCoveredRouteSamples().isEmpty())
                .filter(o -> o.getCoveredRouteSamples().stream().map(RouteSample::route).distinct().count() == 1)
                .findFirst().orElseThrow();
        plan.getPlacements().getFirst().setOption(oneRoute);
        assertThat(score(plan)).isEqualTo(HardSoftScore.ZERO);
        assertThat(plan.getRouteCoverage().values()).contains(0).anyMatch(v -> v > 0);
    }

    @Test
    void sharedCellsCountForEveryRouteThatPassesThem() {
        DefensePlan plan = DefensePlanFactory.fromScenario(two, S2_ONLY);
        long withShared = plan.getTowerOptions().stream()
                .filter(o -> o.getCoveredRouteSamples().size() > o.getCoveredSamples().size()).count();
        assertThat(withShared).as("options that cover a cell of the merged segment").isPositive();
        for (TowerOption o : plan.getTowerOptions()) {
            Set<Integer> cells = o.getCoveredRouteSamples().stream().map(RouteSample::sample).collect(Collectors.toSet());
            assertThat(cells).isEqualTo(new HashSet<>(o.getCoveredSamples()));
        }
    }

    @Test
    void scoreMatchesAnIndependentRecountOnTwoRoutes() {
        DefensePlan plan = DefensePlanFactory.fromScenario(two, S2_ONLY);
        Random rnd = new Random(7);
        var manager = SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1)));
        for (int i = 0; i < 300; i++) {
            randomLayout(plan, rnd);
            int expected = expectedPpm(two, plan);
            assertThat(plan.criterionRaw(Criterion.S2_WEAKEST_ROUTE)).isEqualTo(expected);
            assertThat(manager.update(plan).softScore()).isEqualTo(expected);   // raw weight 1: soft = ppm
        }
    }

    @Test
    void withOneRouteS2IsTheS6Share() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7"));
        int paths = xs.map().pathCells().size();
        Random rnd = new Random(11);
        for (int i = 0; i < 300; i++) {
            randomLayout(plan, rnd);
            assertThat(plan.criterionRaw(Criterion.S2_WEAKEST_ROUTE))
                    .isEqualTo(Math.round(1_000_000.0 * plan.criterionRaw(Criterion.S6_UNIQUE_COVERAGE) / paths));
        }
    }

    @Test
    void boundIsTheShareReachableByAllOptionsTogether() {
        // every cell of both routes is within range of some buildable cell -> 100 %
        assertThat(DefensePlanFactory.fromScenario(two, EvaluationWeights.preset("EQUAL_S1_S7"))
                .getWeights().bounds().of(Criterion.S2_WEAKEST_ROUTE)).isEqualTo(1_000_000);
    }

    @Test
    void s2ChangesTheOptimumOnTwoRoutes() {
        // exact optimum of EQUAL_R2 (S1, S3, S6, S7): all four towers at the merge, 857 794
        List<String> r2 = List.of("c5-3/cannon", "c5-4/cannon", "c5-5/archer", "c6-5/archer");
        // exact optimum of B1 weights (+ S2): towers spread over both routes, 852 061
        List<String> withS2 = List.of("c2-0/archer", "c5-3/cannon", "c2-5/archer", "c6-5/archer");
        DefensePlan a = withLayout(DefensePlanFactory.fromScenario(two, EvaluationWeights.preset("EQUAL_R2")), r2);
        assertThat(score(a)).isEqualTo(HardSoftScore.of(0, 857_794));
        DefensePlan b = withLayout(DefensePlanFactory.fromScenario(two, B1), withS2);
        assertThat(score(b)).isEqualTo(HardSoftScore.of(0, 852_061));
        // the R2 optimum leaves part of a route uncovered; the S2 optimum covers both routes completely
        DefensePlan c = withLayout(DefensePlanFactory.fromScenario(two, B1), r2);
        assertThat(c.criterionRaw(Criterion.S2_WEAKEST_ROUTE)).isLessThan(1_000_000);
        assertThat(b.criterionRaw(Criterion.S2_WEAKEST_ROUTE)).isEqualTo(1_000_000);
        assertThat(score(c).softScore()).isLessThan(852_061);
    }

    @Test
    void solverReachesTheExactS2OptimumOnTwoRoutes() {
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(two, S2_ONLY), config(1_000));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 1_000_000));
    }

    @Test
    void solverReachesTheExactCombinedOptimumOnXs() {
        // exhaustive: B1 weights optimum 924 340, same layout as the EQUAL_R2 optimum (one route: S2 = S6 share)
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(xs, B1), config(2_000));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 924_340));
        assertThat(solved.getPlacements().stream().filter(TowerPlacement::isActive).map(p -> p.getOption().getId()))
                .containsExactlyInAnyOrder("c3-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer");
    }

    @Test
    void incrementalScoreMatchesFullRecalculationOnTwoRoutes() {
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(two, EvaluationWeights.preset("EQUAL_S1_S7")),
                config(100).withEnvironmentMode(EnvironmentMode.FULL_ASSERT));
        assertThat(solved.getScore().hardScore()).isZero();
    }

    @Test
    void reportListsEveryRouteAndItsMinimumIsS2() {
        DefensePlan plan = withLayout(DefensePlanFactory.fromScenario(two, EvaluationWeights.preset("EQUAL_S1_S7")),
                List.of("c5-3/cannon", "c5-4/cannon", "c5-5/archer", "c6-5/archer"));
        plan.setScore(score(plan));
        SolutionReport report = SolutionReport.from(plan);
        assertThat(report.routes()).extracting(SolutionReport.RouteCoverage::routeId)
                .containsExactlyElementsOf(two.map().routes().stream().map(Route::id).toList());
        assertThat(report.routes().stream().mapToInt(SolutionReport.RouteCoverage::sharePpm).min().orElseThrow())
                .isEqualTo(plan.criterionRaw(Criterion.S2_WEAKEST_ROUTE));
        assertThat(report.criteria()).extracting(SolutionReport.CriterionScore::criterion).contains("S2_WEAKEST_ROUTE");
        assertThat(report.criteria().stream().mapToLong(SolutionReport.CriterionScore::points).sum())
                .isEqualTo(plan.getScore().softScore());
        Map<RouteSamples, Integer> cov = plan.getRouteCoverage();
        assertThat(cov).hasSize(2);
        List<Integer> sizes = new ArrayList<>();
        cov.keySet().forEach(r -> sizes.add(r.size()));
        assertThat(sizes).allMatch(s -> s > 0);
    }
}
