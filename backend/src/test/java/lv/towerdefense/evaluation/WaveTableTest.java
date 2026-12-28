package lv.towerdefense.evaluation;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.EnvironmentMode;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.api.SolutionReport;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.WaveRules;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B3 — S4/S5: per-option independent-wave effectiveness table, its signature/cache and its use in the score.
 * Exact optima quoted below come from an exhaustive enumeration of all 12 037 765 feasible XS layouts outside Timefold.
 */
class WaveTableTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    private static TowerOption option(DefensePlan plan, String id) {
        return plan.getTowerOptions().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    private static Scenario withRules(Scenario s, GameRules r) {
        return new Scenario(s.id(), s.name(), s.map(), s.towerTypes(), s.budget(), s.maxTowers(), s.targeting(), r,
                s.routeAssignment());
    }

    @Test
    void valuesAreTheIndependentWaveSimulationOfTheSingleTower() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs);
        for (String id : List.of("c3-3/cannon", "c4-5/archer", "c5-5/magic", "c0-0/archer")) {
            TowerOption o = option(plan, id);
            for (int w : BattleSimulator.REPRESENTATIVE_WAVES) {
                double e = WaveEffectiveness.INITIAL.of(new BattleSimulator(xs, List.of(o)).evaluateWave(w));
                assertThat(o.getWaveEffectivenessPpm(w)).as(id + " wave " + w).isEqualTo(WaveTable.toPpm(e));
            }
        }
        // regression values (r1-0.2, a = 0.7)
        TowerOption c = option(plan, "c3-3/cannon");
        assertThat(c.getWaveEffectiveness()).containsEntry(10, 756_533).containsEntry(25, 284_950)
                .containsEntry(35, 202_714).containsEntry(50, 148_528);
        assertThat(c.rawValue(Criterion.S4_WAVE_25)).isEqualTo(284_950);
        assertThat(c.rawValue(Criterion.S5_WAVE_50)).isEqualTo(148_528);
        assertThat(TowerOption.EMPTY.rawValue(Criterion.S4_WAVE_25)).isZero();
    }

    @Test
    void waves25And50AreDifferentScriptsAndGiveDifferentValues() {
        BattleSimulator sim = new BattleSimulator(xs);
        assertThat(sim.plan(25).spawns()).hasSizeLessThan(sim.plan(50).spawns().size());
        DefensePlan plan = DefensePlanFactory.fromScenario(xs);
        long differ = plan.getTowerOptions().stream().filter(o -> !o.isEmpty())
                .filter(o -> o.getWaveEffectivenessPpm(25) != o.getWaveEffectivenessPpm(50)).count();
        assertThat(differ).isPositive();
        // a single tower is weaker against the harder wave
        assertThat(plan.getTowerOptions().stream().filter(o -> !o.isEmpty())
                .allMatch(o -> o.getWaveEffectivenessPpm(50) <= o.getWaveEffectivenessPpm(25))).isTrue();
    }

    @Test
    void iceAloneIsWorthNothingInAnIndependentWave() {
        // Q-SIM3-2: Ice only slows, so on its own it prevents nothing and deals no damage
        DefensePlan plan = DefensePlanFactory.fromScenario(xs);
        assertThat(plan.getTowerOptions().stream().filter(o -> !o.isEmpty() && o.getType().id().equals("ice"))
                .flatMap(o -> o.getWaveEffectiveness().values().stream())).isNotEmpty().allMatch(v -> v == 0);
    }

    @Test
    void signatureChangesWithTargetingRulesAndA() {
        List<Integer> w = WaveTable.wavesOf(xs);
        String base = WaveTable.signature(xs, w, WaveEffectiveness.INITIAL);
        assertThat(WaveTable.signature(ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"), w,
                WaveEffectiveness.INITIAL)).isEqualTo(base);
        Map<String, TargetPriority> targeting = new HashMap<>(xs.targeting());
        targeting.put("archer", TargetPriority.STRONGEST);
        Scenario retargeted = new Scenario(xs.id(), xs.name(), xs.map(), xs.towerTypes(), xs.budget(), xs.maxTowers(),
                targeting, xs.rules(), xs.routeAssignment());
        assertThat(WaveTable.signature(retargeted, w, WaveEffectiveness.INITIAL)).isNotEqualTo(base);
        WaveRules wr = xs.rules().waves();
        WaveRules harder = new WaveRules(wr.waves(), wr.countBase(), wr.countDivisor(), wr.hpGrowthPerWave() + 0.001,
                wr.intervalStart(), wr.intervalStep(), wr.intervalMin(), wr.composition(), wr.pauseBetweenWaves());
        GameRules r = xs.rules();
        Scenario other = withRules(xs, new GameRules(r.version(), r.baseHp(), r.tickSeconds(), r.towerTypes(),
                r.enemyTypes(), harder, r.defaultTargeting()));
        assertThat(WaveTable.signature(other, w, WaveEffectiveness.INITIAL)).isNotEqualTo(base);
        assertThat(WaveTable.signature(xs, w, new WaveEffectiveness(0.5))).isNotEqualTo(base);
        assertThat(WaveTable.signature(xs, List.of(25, 50), WaveEffectiveness.INITIAL)).isNotEqualTo(base);
    }

    @Test
    void retargetingChangesTheValuesOfTheAffectedType() {
        Map<String, TargetPriority> targeting = new HashMap<>(xs.targeting());
        targeting.put("cannon", TargetPriority.LAST);
        Scenario retargeted = new Scenario(xs.id(), xs.name(), xs.map(), xs.towerTypes(), xs.budget(), xs.maxTowers(),
                targeting, xs.rules(), xs.routeAssignment());
        DefensePlan a = DefensePlanFactory.fromScenario(xs);
        DefensePlan b = DefensePlanFactory.fromScenario(retargeted);
        assertThat(a.getWaveTableInfo().signature()).isNotEqualTo(b.getWaveTableInfo().signature());
        assertThat(a.getTowerOptions().stream().filter(o -> !o.isEmpty() && o.getType().id().equals("cannon"))
                .anyMatch(o -> !o.getWaveEffectiveness().equals(option(b, o.getId()).getWaveEffectiveness()))).isTrue();
    }

    @Test
    void fileCacheRoundTripAndForeignFileIsRecomputed(@TempDir Path dir) throws Exception {
        List<TowerOption> options = DefensePlanFactory.fromScenario(xs).getTowerOptions();
        WaveTableCache.clearMemory();
        var first = WaveTableCache.get(xs, options, WaveEffectiveness.INITIAL, dir);
        assertThat(first.info().source()).isEqualTo(WaveTableCache.Source.COMPUTED);
        Path file = Path.of(first.info().file());
        assertThat(file).exists().hasFileName(first.info().signature() + ".wave.json");
        WaveTableCache.clearMemory();
        var second = WaveTableCache.get(xs, options, WaveEffectiveness.INITIAL, dir);
        assertThat(second.info().source()).isEqualTo(WaveTableCache.Source.FILE);
        assertThat(second.table()).isEqualTo(first.table());
        assertThat(WaveTableCache.get(xs, options, WaveEffectiveness.INITIAL, dir).info().source())
                .isEqualTo(WaveTableCache.Source.RAM);
        // a file under the right name with another signature inside is not trusted
        Files.writeString(file, Files.readString(file).replace(first.info().signature(), "0".repeat(64)));
        WaveTableCache.clearMemory();
        var third = WaveTableCache.get(xs, options, WaveEffectiveness.INITIAL, dir);
        assertThat(third.info().source()).isEqualTo(WaveTableCache.Source.COMPUTED);
        assertThat(third.table().rows()).isEqualTo(first.table().rows());
        assertThat(first.info().simulations()).isEqualTo(164 * 4);
        assertThat(first.info().computeMillis()).isPositive();
        assertThat(first.info().approxBytes()).isPositive();
    }

    @Test
    void failedCacheWriteDoesNotFailSolving(@TempDir Path dir) throws Exception {
        // B8b: the file cache is optional; e.g. two processes writing one signature at once on Windows must not crash
        Path blocker = dir.resolve("not-a-dir");
        Files.writeString(blocker, "x");
        assertThat(WaveTableCache.writeAtomically(blocker.resolve("a.wave.json"), tmp -> Files.writeString(tmp, "{}")))
                .isFalse();
        assertThat(WaveTableCache.writeAtomically(dir.resolve("b.wave.json"), tmp -> {
            throw new java.io.IOException("simulated");
        })).isFalse();
        assertThat(dir.toFile().list()).containsExactly("not-a-dir");   // no temporary file left behind
        List<TowerOption> options = DefensePlanFactory.fromScenario(xs).getTowerOptions();
        WaveTableCache.clearMemory();
        var r = WaveTableCache.get(xs, options, WaveEffectiveness.INITIAL, blocker);
        assertThat(r.info().source()).isEqualTo(WaveTableCache.Source.COMPUTED);
        assertThat(r.info().file()).isNull();
        assertThat(WaveTableCache.writeAtomically(dir.resolve("c.wave.json"), tmp -> Files.writeString(tmp, "{}")))
                .isTrue();
    }

    @Test
    void computationIsDeterministic() {
        List<TowerOption> options = DefensePlanFactory.fromScenario(xs).getTowerOptions();
        WaveTable a = WaveTable.compute(xs, options, WaveEffectiveness.INITIAL);
        WaveTable b = WaveTable.compute(xs, options, WaveEffectiveness.INITIAL);
        assertThat(b.rows()).isEqualTo(a.rows());
        assertThat(b.signature()).isEqualTo(a.signature());
    }

    @Test
    void solverReachesTheExactS4AndS5Optima() {
        // exhaustive: S4 alone 1 036 250 (c3-3 cannon, c3-5 cannon, c4-5 archer, c6-5 archer), S5 alone 552 150
        var s4 = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.only(Criterion.S4_WAVE_25)));
        assertThat(s4.getScore()).isEqualTo(HardSoftScore.of(0, 1_036_250));
        var s5 = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.only(Criterion.S5_WAVE_50)));
        assertThat(s5.getScore()).isEqualTo(HardSoftScore.of(0, 552_150));
    }

    @Test
    void equalImplementedOptimumAndExplanationOnXs() {
        // exhaustive: EQUAL_S1_S7 (= EQUAL_IMPLEMENTED of B5; S7 = savings) optimum 780 897 (before B5, with the legacy v1
        // S7: 895 887, same layout); in the battle this layout completes 40 waves (EQUAL_R2: 39)
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver()
                .solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7")));
        assertThat(solved.getScore()).isEqualTo(HardSoftScore.of(0, 780_897));
        assertThat(solved.getPlacements().stream().filter(TowerPlacement::isActive).map(p -> p.getOption().getId()))
                .containsExactlyInAnyOrder("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer");
        SolutionReport report = SolutionReport.from(solved);
        assertThat(report.criteria().stream().mapToLong(SolutionReport.CriterionScore::points).sum())
                .isEqualTo(solved.getScore().softScore());
        assertThat(report.waveTable()).isNotNull();
        assertThat(report.waveTable().signature()).hasSize(64);
        assertThat(report.towers()).allMatch(t -> t.wave25() >= t.wave50());
    }

    @Test
    void incrementalScoreMatchesFullRecalculationWithS4AndS5() {
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(100).withEnvironmentMode(EnvironmentMode.FULL_ASSERT))
                .buildSolver().solve(DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("EQUAL_S1_S7")));
        assertThat(solved.getScore().hardScore()).isZero();
    }
}
