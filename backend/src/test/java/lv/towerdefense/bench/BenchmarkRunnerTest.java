package lv.towerdefense.bench;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** D2 — initial solutions are feasible and reproducible; benchmark runs are reproducible under a move limit. */
class BenchmarkRunnerTest {

    private static final Scenario XS = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static void assertFeasible(DefensePlan p) {
        List<TowerPlacement> active = p.getPlacements().stream().filter(TowerPlacement::isActive).toList();
        Set<String> cells = new HashSet<>();
        active.forEach(t -> assertThat(cells.add(t.getCellId())).isTrue());
        assertThat(p.getTotalPrice()).isLessThanOrEqualTo(p.getBudget());
        assertThat(active.size()).isLessThanOrEqualTo(p.getMaxTowers());
        assertThat(p.getPlacements()).allMatch(t -> t.getOption() != null);   // fully initialised
    }

    @Test
    void greedyIsFeasibleDeterministicAndMyopicUnderTheBudget() {
        // S1 alone: greedy by marginal score reaches 38, below the exact XS optimum 47 (LocalSearchTest,
        // ExactEnumeratorTest) — the largest single gains use up the budget early (a measured D4 observation)
        DefensePlan p = DefensePlanFactory.fromScenario(XS, EvaluationWeights.only(lv.towerdefense.domain.Criterion.S1_COVERAGE));
        InitialSolutions.greedy(p);
        assertFeasible(p);
        long s1 = InitialSolutions.softScore(p);
        assertThat(s1).isEqualTo(38L).isLessThanOrEqualTo(47L);
        DefensePlan q = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S8"));
        InitialSolutions.greedy(q);
        assertFeasible(q);
        DefensePlan q2 = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S8"));
        InitialSolutions.greedy(q2);
        assertThat(q2.getPlacements().stream().map(TowerPlacement::toString).toList())
                .isEqualTo(q.getPlacements().stream().map(TowerPlacement::toString).toList());
    }

    @Test
    void randomIsFeasibleAndReproduciblePerSeed() {
        DefensePlan a = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S7"));
        DefensePlan b = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S7"));
        DefensePlan c = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S7"));
        InitialSolutions.random(a, 7);
        InitialSolutions.random(b, 7);
        InitialSolutions.random(c, 8);
        assertFeasible(a);
        assertFeasible(c);
        assertThat(a.getPlacements().toString()).isEqualTo(b.getPlacements().toString());
        assertThat(a.getPlacements().toString()).isNotEqualTo(c.getPlacements().toString());
    }

    @Test
    void softScoreOfInitialSolutionsEqualsTimefoldsScore() {
        DefensePlan p = DefensePlanFactory.fromScenario(XS, EvaluationWeights.preset("PROFILE_S1_S8"));
        InitialSolutions.random(p, 3);
        long mine = InitialSolutions.softScore(p);
        var score = ai.timefold.solver.core.api.solver.SolutionManager.<DefensePlan,
                ai.timefold.solver.core.api.score.HardSoftScore>create(
                ai.timefold.solver.core.api.solver.SolverFactory.create(
                        ai.timefold.solver.core.config.solver.SolverConfig.createFromXmlResource("solverConfig.xml")))
                .update(p);
        assertThat(score.hardScore()).isZero();
        assertThat(score.softScore()).isEqualTo(mine);
    }

    @Test
    void moveLimitedRunsAreReproducibleAndPlayTheBattle() {
        EvaluationWeights w = EvaluationWeights.preset("PROFILE_S1_S8");
        for (String init : List.of("CH", "GREEDY", "RANDOM")) {
            var r = new BenchmarkRunner.Run("t", "PROFILE_S1_S8", w, "moves", 3_000, "TABU_SEARCH", init, 1);
            BenchmarkRunner.Outcome a = BenchmarkRunner.run(XS, r), b = BenchmarkRunner.run(XS, r);
            assertThat(a.hard()).isZero();
            assertThat(a.soft()).isEqualTo(b.soft()).isGreaterThanOrEqualTo(a.initSoft());
            assertThat(a.layout()).isEqualTo(b.layout());
            assertThat(a.moves()).isBetween(3_000L, 3_000L + 2_000L);   // the limit is checked per step
            assertThat(a.battle().wavesCompleted()).isEqualTo(b.battle().wavesCompleted()).isBetween(1, 50);
            // effort columns (R-VER): steps are reproducible; a step is an accepted move, not an evaluated one
            assertThat(a.lsSteps()).isEqualTo(b.lsSteps()).isPositive().isLessThanOrEqualTo(a.moves());
            assertThat(a.lsBestStep()).isEqualTo(b.lsBestStep()).isLessThan(a.lsSteps());
            assertThat(a.chSteps()).isEqualTo(init.equals("CH") ? XS.maxTowers() : 0);
            assertThat(a.scoreCalcs()).isEqualTo(b.scoreCalcs()).isPositive();
            assertThat(a.prepareMs()).isNotNegative();
        }
        var ch = BenchmarkRunner.run(XS, new BenchmarkRunner.Run("t", "x", w, "moves", 0, "CH_ONLY", "CH", 0));
        assertThat(ch.soft()).isEqualTo(ch.initSoft());
        var g = BenchmarkRunner.run(XS, new BenchmarkRunner.Run("t", "x", w, "moves", 0, "INIT_ONLY", "GREEDY", 0));
        assertThat(g.moves()).isZero();
        assertThat(g.soft()).isEqualTo(g.initSoft());
        assertThat(BenchmarkRunner.weights("S1=2,S5=1").weight(lv.towerdefense.domain.Criterion.S1_COVERAGE))
                .isEqualTo(2);
    }

    @Test
    void csvRowsMatchTheHeaderAndTheManifestHoldsNoSecrets() {
        EvaluationWeights w = EvaluationWeights.preset("PROFILE_S1_S8");
        var r = new BenchmarkRunner.Run("t", "PROFILE_S1_S8", w, "moves", 1_000, "TABU_SEARCH", "CH", 0);
        String row = BenchmarkRunner.csv(XS, "xs", "other", r, BenchmarkRunner.run(XS, r));
        assertThat(row.split(",", -1)).hasSize(BenchmarkRunner.HEADER.split(",").length);
        var m = RunManifest.describe(new String[] {"--tag", "t"}, 2, 7, 1_000, 3_500);
        assertThat(m).containsEntry("wallMs", 2_500L).containsEntry("threads", 2).containsEntry("runs", 7)
                .containsKeys("java", "jvm", "os", "logicalCpus", "maxHeapMb", "cpu", "timefold", "gitCommit", "gitDirty")
                .doesNotContainKeys("user", "host", "env", "license");
    }

    @Test
    void weightCandidatesAreReproducibleAndValid() {
        List<String> a = WeightCandidates.generate(20, 42, 20), b = WeightCandidates.generate(20, 42, 20);
        assertThat(a).isEqualTo(b).hasSize(32).doesNotHaveDuplicates();
        assertThat(a.subList(0, 5)).containsExactly("PROFILE_S1_S3", "PROFILE_S1_S5", "PROFILE_S1_S7",
                "PROFILE_S1_S8", "S1=1");
        assertThat(WeightCandidates.generate(20, 43, 20)).isNotEqualTo(a);
        a.forEach(spec -> assertThat(BenchmarkRunner.weights(spec).totalWeight()).isPositive());
    }

    @Test
    void parallelMoveLimitedRunsWriteTheSameRowsAsSequentialOnes(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws Exception {
        String xs = java.nio.file.Path.of("src/main/resources/scenarios/xs-8x8.json").toString();
        java.nio.file.Path wf = dir.resolve("w.txt");
        java.nio.file.Files.writeString(wf, "# candidates\nPROFILE_S1_S8\nS1=2,S5=1\n");
        List<String> rows = new java.util.ArrayList<>();
        for (String threads : List.of("1", "3")) {
            java.nio.file.Path out = dir.resolve("t" + threads + ".csv");
            BenchmarkRunner.main(new String[]{"--out", out.toString(), "--control", "moves", "--limit", "xs=2000",
                    "--algorithms", "TS", "--seeds", "0,1", "--weights-file", wf.toString(), "--threads", threads,
                    "--tag", "p", xs});
            List<String> lines = java.nio.file.Files.readAllLines(out);
            assertThat(lines).hasSize(1 + 2 * 2);
            // drop the wall-time columns (timeMs, timeToBestMs, movesPerSec, prepareMs) before comparing
            rows.add(lines.stream().skip(1).map(l -> {
                String[] c = l.split(",", -1);
                c[15] = c[16] = c[18] = c[27] = "";
                return String.join(",", c);
            }).sorted().toList().toString());
        }
        assertThat(rows.get(1)).isEqualTo(rows.get(0)).contains("S1=2;S5=1");
        assertThat(java.nio.file.Files.readString(dir.resolve("t3.csv.env.json")))
                .contains("\"threads\" : 3", "\"runs\" : 4", "td-run-env/1");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> BenchmarkRunner.main(new String[]{"--out",
                dir.resolve("x.csv").toString(), "--control", "time", "--threads", "2", xs}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
