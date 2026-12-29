package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.analysis.ScoreAnalysis;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.api.SolutionReport;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.WeightProfiles;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * B6v2 — versioned ablation profiles S1–S3 / S1–S5 / S1–S7 / S1–S8 with fixed normalisation; the explanation and
 * Timefold's own score analysis agree with the score per criterion. Exact optima quoted below come from an exhaustive
 * enumeration of all feasible layouts outside Timefold.
 */
class WeightProfilesTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static final Map<String, Set<Criterion>> EXPECTED = Map.of(
            "PROFILE_S1_S3", EnumSet.of(Criterion.S1_COVERAGE, Criterion.S2_WEAKEST_ROUTE, Criterion.S3_ANGLE),
            "PROFILE_S1_S5", EnumSet.range(Criterion.S1_COVERAGE, Criterion.S5_WAVE_50),
            "PROFILE_S1_S7", EnumSet.range(Criterion.S1_COVERAGE, Criterion.S7_SAVINGS),
            "PROFILE_S1_S8", EnumSet.range(Criterion.S1_COVERAGE, Criterion.S8_SYNERGY));

    /** Score rule name of each criterion (constraint names are the explanation's link to Timefold's analysis). */
    private static final Map<Criterion, String> RULE = Map.of(
            Criterion.S1_COVERAGE, DefenseConstraintProvider.ROUTE_COVERAGE,
            Criterion.S2_WEAKEST_ROUTE, DefenseConstraintProvider.WEAKEST_ROUTE,
            Criterion.S3_ANGLE, DefenseConstraintProvider.ATTACK_ANGLE,
            Criterion.S4_WAVE_25, DefenseConstraintProvider.WAVE_25,
            Criterion.S5_WAVE_50, DefenseConstraintProvider.WAVE_50,
            Criterion.S6_UNIQUE_COVERAGE, DefenseConstraintProvider.UNIQUE_COVERAGE,
            Criterion.S7_SAVINGS, DefenseConstraintProvider.SAVINGS,
            Criterion.S8_SYNERGY, DefenseConstraintProvider.SYNERGY,
            Criterion.LEGACY_COST_EFFICIENCY, DefenseConstraintProvider.COST_EFFICIENCY);

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    @Test
    void profilesFileIsVersionedAndHoldsExactlyTheFourAblationProfiles() {
        WeightProfiles p = WeightProfiles.get();
        assertThat(p.files()).extracting(WeightProfiles::version).containsExactly("w1", "w2");
        WeightProfiles v1 = p.files().get(0);
        assertThat(v1.status()).contains("PROPOSED");
        assertThat(v1.profiles()).containsOnlyKeys(EXPECTED.keySet());
        assertThat(p.profiles()).containsOnlyKeys(java.util.stream.Stream.concat(EXPECTED.keySet().stream(),
                java.util.stream.Stream.of("PROFILE_REG")).toList());
        EXPECTED.forEach((name, crits) -> {
            EvaluationWeights w = EvaluationWeights.preset(name);
            assertThat(w.mode()).isEqualTo(EvaluationWeights.Mode.NORMALIZED);
            assertThat(w.name()).isEqualTo(name);
            assertThat(w.weightsVersion()).isEqualTo("w1");
            for (Criterion c : Criterion.values()) {
                assertThat(w.weight(c)).as(name + " " + c).isEqualTo(crits.contains(c) ? 1 : 0);
            }
        });
        assertThat(EvaluationWeights.preset("EQUAL_R2").weightsVersion()).isEqualTo(EvaluationWeights.CODE_PRESETS);
        assertThat(EvaluationWeights.only(Criterion.S1_COVERAGE).name()).isNull();
        assertThat(EvaluationWeights.presetNames()).contains("EQUAL_IMPLEMENTED", "EQUAL_R2", "EQUAL_S1_S7",
                "PROFILE_S1_S3", "PROFILE_S1_S8");
        // the frozen code preset and the (so far equal) profile give the same weights
        assertThat(EvaluationWeights.preset("PROFILE_S1_S7").asMap())
                .isEqualTo(EvaluationWeights.preset("EQUAL_S1_S7").asMap());
    }

    @Test
    void regressionProfileOfD6IsAFileOfItsOwn() {
        WeightProfiles p = WeightProfiles.get();
        WeightProfiles v2 = p.files().get(1);
        assertThat(v2.status()).contains("APPROVED").contains("D6-3");
        assertThat(v2.profiles()).containsOnlyKeys("PROFILE_REG");
        assertThat(p.versionOf("PROFILE_REG")).isEqualTo("w2");
        assertThat(p.versionOf("PROFILE_S1_S8")).isEqualTo("w1");
        assertThat(p.versionOf("NO_SUCH")).isNull();
        EvaluationWeights reg = EvaluationWeights.preset("PROFILE_REG");
        assertThat(reg.mode()).isEqualTo(EvaluationWeights.Mode.NORMALIZED);
        assertThat(reg.weightsVersion()).isEqualTo("w2");
        // D6b (EXP-34) point estimate x100, frozen before the test2 set was solved
        Map<Criterion, Integer> expected = Map.of(Criterion.S1_COVERAGE, 14, Criterion.S2_WEAKEST_ROUTE, 7,
                Criterion.S3_ANGLE, 16, Criterion.S4_WAVE_25, 22, Criterion.S5_WAVE_50, 21,
                Criterion.S8_SYNERGY, 20);
        for (Criterion c : Criterion.values()) {
            assertThat(reg.weight(c)).as(c.name()).isEqualTo(expected.getOrDefault(c, 0));
        }
        assertThat(EvaluationWeights.presetNames()).contains("PROFILE_REG");
        SolutionReport r = SolutionReport.from(DefensePlanFactory.fromScenario(xs, reg));
        assertThat(r.weightPreset()).isEqualTo("PROFILE_REG");
        assertThat(r.weightsVersion()).isEqualTo("w2");
        assertThat(r.normalizationVersion()).isEqualTo("N1");
    }

    @Test
    void aProfileNameMayBeDefinedInOneFileOnly() {
        String a = """
                {"schema": "td-weights/1", "version": "a", "normalization": "N1", "profiles": {"P": {"S1_COVERAGE": 2}}}""";
        String b = a.replace("\"a\"", "\"b\"");
        String c = b.replace("\"P\"", "\"Q\"");
        assertThatThrownBy(() -> WeightProfiles.merge(List.of(WeightProfiles.parse(a), WeightProfiles.parse(b))))
                .hasMessageContaining("P").hasMessageContaining("a").hasMessageContaining("b");
        WeightProfiles m = WeightProfiles.merge(List.of(WeightProfiles.parse(a), WeightProfiles.parse(c)));
        assertThat(m.versionOf("P")).isEqualTo("a");
        assertThat(m.versionOf("Q")).isEqualTo("b");
    }

    @Test
    void invalidWeightFilesAreRejected() {
        String ok = """
                {"schema": "td-weights/1", "version": "t", "normalization": "N1", "profiles": {"P": {"S1_COVERAGE": 2}}}""";
        assertThat(WeightProfiles.parse(ok).profiles().get("P")).containsEntry(Criterion.S1_COVERAGE, 2);
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace("td-weights/1", "x")))
                .hasMessageContaining("schema");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace("\"N1\"", "\"N0\""))).hasMessageContaining("N1");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace("\"t\"", "\"\""))).hasMessageContaining("version");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace("S1_COVERAGE", "S9_X")))
                .hasMessageContaining("unknown criterion");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace("S1_COVERAGE", "LEGACY_COST_EFFICIENCY")))
                .hasMessageContaining("legacy");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace(": 2}", ": -1}"))).hasMessageContaining("non-negative");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace(": 2}", ": 1.5}"))).hasMessageContaining("integer");
        assertThatThrownBy(() -> WeightProfiles.parse(ok.replace(": 2}", ": 0}"))).hasMessageContaining("> 0");
    }

    @Test
    void reportNamesWeightsVersionAndNormalization() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S5"));
        SolutionReport r = SolutionReport.from(plan);
        assertThat(r.weightPreset()).isEqualTo("PROFILE_S1_S5");
        assertThat(r.weightsVersion()).isEqualTo("w1");
        assertThat(r.normalizationVersion()).isEqualTo("N1");
        SolutionReport raw = SolutionReport.from(DefensePlanFactory.fromScenario(xs));
        assertThat(raw.weightPreset()).isNull();
        assertThat(raw.normalizationVersion()).isNull();
    }

    @Test
    void boundsAreFixedPerInstanceNotPerLayout() {
        DefensePlan a = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        DefensePlan b = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        assertThat(a.getWeights().bounds()).isEqualTo(b.getWeights().bounds());
        var solved = SolverFactory.<DefensePlan>create(config(50)).buildSolver().solve(a);
        assertThat(solved.getWeights().bounds()).isEqualTo(b.getWeights().bounds());
        for (Criterion c : EXPECTED.get("PROFILE_S1_S8")) {
            assertThat(b.getWeights().bounds().of(c)).as(c.name()).isPositive();
        }
    }

    @Test
    void explanationAndTimefoldAnalysisAgreePerCriterionForEveryProfile() {
        var manager = SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1)));
        Random rnd = new Random(11);
        for (String name : WeightProfiles.get().profiles().keySet()) {
            DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset(name));
            List<TowerOption> built = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
            for (int k = 0; k < 40; k++) {
                for (TowerPlacement p : plan.getPlacements()) {
                    p.setOption(rnd.nextInt(4) == 0 ? TowerOption.EMPTY : built.get(rnd.nextInt(built.size())));
                }
                HardSoftScore score = manager.update(plan);
                ScoreAnalysis<HardSoftScore> analysis = manager.analyze(plan);
                long sum = 0;
                for (Criterion c : Criterion.values()) {
                    long points = plan.criterionPoints(c);
                    var ca = analysis.getConstraintAnalysis(RULE.get(c));
                    long timefold = ca == null ? 0 : ca.score().softScore();
                    assertThat(timefold).as(name + " " + c + " layout " + k).isEqualTo(points);
                    sum += points;
                }
                assertThat(sum).as(name + " layout " + k).isEqualTo(score.softScore());
                SolutionReport report = SolutionReport.from(plan);
                assertThat(report.criteria().stream().mapToLong(SolutionReport.CriterionScore::points).sum())
                        .isEqualTo(score.softScore());
            }
        }
    }

    @Test
    void solverReachesTheExactOptimaOfTheS1S3AndS1S5Profiles() {
        // exhaustive (12 037 765 XS layouts): S1–S3 945 262 (battle 39 waves), S1–S5 894 170 (battle 40 waves);
        // S1–S7 780 897 and S1–S8 650 143 are checked in WaveTableTest / SynergyTest
        var s13 = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S3")));
        assertThat(s13.getScore()).isEqualTo(HardSoftScore.of(0, 945_262));
        var s15 = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S5")));
        assertThat(s15.getScore()).isEqualTo(HardSoftScore.of(0, 894_170));
        assertThat(s15.getPlacements().stream().filter(TowerPlacement::isActive).map(p -> p.getOption().getId()))
                .containsExactlyInAnyOrder("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c4-5/archer");
    }
}
