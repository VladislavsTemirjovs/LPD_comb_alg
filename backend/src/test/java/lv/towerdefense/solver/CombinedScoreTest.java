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
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.ScoreBounds;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Weighted, normalised combination of the implemented criteria (S1, S2, S3, S6, S7) and consistency of the
 * per-criterion explanation. EQUAL_R2 is the frozen R2 preset (S1, S3, S6, S7).
 */
class CombinedScoreTest {

    private static final Logger LOG = LoggerFactory.getLogger(CombinedScoreTest.class);

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    private static DefensePlan solve(DefensePlan problem, SolverConfig config) {
        return SolverFactory.<DefensePlan>create(config).buildSolver().solve(problem);
    }

    @Test
    void xsBoundsMatchIndependentPythonComputation() {
        ScoreBounds b = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7"))
                .getWeights().bounds();
        assertThat(b.of(Criterion.S1_COVERAGE)).isEqualTo(50);
        assertThat(b.of(Criterion.S3_ANGLE)).isEqualTo(25076);
        assertThat(b.of(Criterion.S6_UNIQUE_COVERAGE)).isEqualTo(23);
        assertThat(b.of(Criterion.LEGACY_COST_EFFICIENCY)).isEqualTo(3727);
        assertThat(b.of(Criterion.S7_SAVINGS)).isEqualTo(1_000_000);   // B5: the empty layout's savings
        // single route, fully reachable by the union of all options -> S2 bound = 100 %
        assertThat(b.of(Criterion.S2_WEAKEST_ROUTE)).isEqualTo(1_000_000);
        // S4/S5 (B3): sum of the 4 best per-cell single-tower E_25 / E_50 (ppm) from the wave table
        assertThat(b.of(Criterion.S4_WAVE_25)).isEqualTo(1_135_803);
        assertThat(b.of(Criterion.S5_WAVE_50)).isEqualTo(651_080);
        // S8 without weight -> no pair table is computed, so no bound
        assertThat(b.of(Criterion.S8_SYNERGY)).isZero();
    }

    @Test
    void equalWeightsSolveIsConsistentWithItsExplanation() {
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_R2")),
                config(2_000));
        SolutionReport report = SolutionReport.from(solved);
        LOG.info("XS EQUAL_R2 score {}, criteria {}", solved.getScore(), report.criteria());

        // independent Python brute force over all layouts: optimum 916 294
        // (c3-3 cannon, c4-3 cannon, c3-5 archer, c5-5 archer)
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 916_294));
        // explanation adds up exactly to the soft score
        assertThat(report.criteria()).extracting(SolutionReport.CriterionScore::criterion)
                .containsExactly("S1_COVERAGE", "S3_ANGLE", "S6_UNIQUE_COVERAGE", "LEGACY_COST_EFFICIENCY");
        assertThat(report.criteria().stream().mapToLong(SolutionReport.CriterionScore::points).sum())
                .isEqualTo(solved.getScore().softScore());
        // normalised shares are in [0, 1] and Q = soft / SCALE is at most 1 (plus rounding)
        assertThat(report.criteria()).allMatch(c -> c.normalized() >= 0 && c.normalized() <= 1);
        assertThat(solved.getScore().softScore()).isLessThanOrEqualTo(EvaluationWeights.SCALE + 50);
        // each criterion's points equal Timefold's own per-constraint score analysis
        var analysis = SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1)))
                .analyze(solved);
        Map<String, Long> byConstraint = new HashMap<>();
        analysis.constraintMap().forEach((ref, a) -> byConstraint.put(ref.id(), a.score().softScore()));
        assertThat(byConstraint.get(DefenseConstraintProvider.ROUTE_COVERAGE))
                .isEqualTo(solved.criterionPoints(Criterion.S1_COVERAGE));
        assertThat(byConstraint.get(DefenseConstraintProvider.UNIQUE_COVERAGE))
                .isEqualTo(solved.criterionPoints(Criterion.S6_UNIQUE_COVERAGE));
        assertThat(byConstraint.get(DefenseConstraintProvider.COST_EFFICIENCY))
                .isEqualTo(solved.criterionPoints(Criterion.LEGACY_COST_EFFICIENCY));
        assertThat(byConstraint.get(DefenseConstraintProvider.ATTACK_ANGLE))
                .isEqualTo(solved.criterionPoints(Criterion.S3_ANGLE));
    }

    @Test
    void equalWeightsIncrementalScoreMatchesFullRecalculation() {
        // FULL_ASSERT recalculates every evaluated move from scratch; with 165 options the double ChangeMove
        // neighbourhood is large, so a short run (R2: the 2 000-step FULL_ASSERT run took ~3 min)
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7")),
                config(100).withEnvironmentMode(EnvironmentMode.FULL_ASSERT));
        assertThat(solved.getScore().hardScore()).isZero();
    }

    @Test
    void normalisedSingleCriterionHasTheSameOptimumAsRaw() {
        // S1 optimum 47 of bound 50 -> 0.94 -> 940 000 soft (independent brute force)
        DefensePlan solved = solve(DefensePlanFactory.fromScenario(xs,
                EvaluationWeights.normalized(Map.of(Criterion.S1_COVERAGE, 1))), config(2_000));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 940_000));
        assertThat(solved.criterionRaw(Criterion.S1_COVERAGE)).isEqualTo(47);
    }

    @Test
    void weightsOnlyScaleRelativeImportance() {
        // multiplying all weights by the same factor does not change the score (weights are divided by their sum)
        var once = DefensePlanFactory.fromScenario(xs, EvaluationWeights.normalized(
                Map.of(Criterion.S1_COVERAGE, 1, Criterion.S6_UNIQUE_COVERAGE, 1)));
        var tripled = DefensePlanFactory.fromScenario(xs, EvaluationWeights.normalized(
                Map.of(Criterion.S1_COVERAGE, 3, Criterion.S6_UNIQUE_COVERAGE, 3)));
        assertThat(solve(once, config(500)).getScore()).isEqualTo(solve(tripled, config(500)).getScore());
    }

    @Test
    void allPresetsProduceFeasibleSolutionsOnXs() {
        for (String name : EvaluationWeights.presets().keySet()) {
            DefensePlan solved = solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset(name)),
                    config(500));
            assertThat(solved.getScore().hardScore()).as(name).isZero();
            long explained = Arrays.stream(Criterion.values()).mapToLong(solved::criterionPoints).sum();
            assertThat(explained).as(name).isEqualTo(solved.getScore().softScore());
        }
    }
}
