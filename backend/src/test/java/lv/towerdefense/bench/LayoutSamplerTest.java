package lv.towerdefense.bench;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** D6 — the layout sampler's features reproduce the soft score, its neighbours are feasible, its CSV is complete. */
class LayoutSamplerTest {

    private static final Path XS = Path.of("src/main/resources/scenarios/xs-8x8.json");

    @Test
    void weightedFeaturesEqualTheSoftScoreUpToRounding() throws Exception {
        Scenario sc = InstanceProfiler.load(XS);
        DefensePlan plan = LayoutSampler.plan(sc);
        EvaluationWeights w = plan.getWeights();
        for (long seed = 0; seed < 20; seed++) {
            InitialSolutions.random(plan, seed);
            double[] f = LayoutSampler.features(plan);
            double q = 0;
            for (int i = 0; i < f.length; i++) {
                q += (double) w.weight(LayoutSampler.CRITERIA.get(i)) / w.totalWeight() * f[i];
            }
            // one rounding (≤ 0.5 point) per match: per tower and criterion, per covered sample (S6), per pair (S8)
            assertThat(q * EvaluationWeights.SCALE).isCloseTo(InitialSolutions.softScore(plan), within(200.0));
        }
    }

    @Test
    void neighboursAreFeasibleDifferentAndReproducible() throws Exception {
        Scenario sc = InstanceProfiler.load(XS);
        DefensePlan plan = LayoutSampler.plan(sc);
        List<TowerOption> options = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        InitialSolutions.random(plan, 3);
        List<TowerOption> base = plan.getPlacements().stream().filter(TowerPlacement::isActive)
                .map(TowerPlacement::getOption).toList();
        SplittableRandom a = new SplittableRandom(1), b = new SplittableRandom(1);
        for (int i = 0; i < 50; i++) {
            List<TowerOption> n = LayoutSampler.neighbor(sc, options, base, a);
            assertThat(n).isNotNull();
            assertThat(LayoutSampler.feasible(sc, n)).isTrue();
            assertThat(LayoutSampler.key(n)).isNotEqualTo(LayoutSampler.key(base));
            assertThat(LayoutSampler.key(LayoutSampler.neighbor(sc, options, base, b))).isEqualTo(LayoutSampler.key(n));
        }
        assertThat(LayoutSampler.neighbor(sc, options, List.of(), a)).hasSize(1);
    }

    @Test
    void mainWritesOneFeasibleRowPerLayout(@TempDir Path dir) throws Exception {
        Path out = dir.resolve("s.csv");
        LayoutSampler.main(new String[]{"--out", out.toString(), "--random", "5", "--solver", "2", "--neighbors", "2",
                "--moves", "xs=2000", "--threads", "2", XS.toString()});
        List<String> lines = Files.readAllLines(out);
        assertThat(lines.get(0)).isEqualTo(LayoutSampler.HEADER);
        List<String[]> rows = lines.stream().skip(1).map(l -> l.split(",", -1)).toList();
        assertThat(rows).hasSize(5 + 2 + 2 * 2);
        assertThat(rows.stream().filter(r -> r[4].equals("random"))).hasSize(5);
        assertThat(rows.stream().filter(r -> r[4].equals("solver"))).hasSize(2);
        for (String[] r : rows) {
            assertThat(r).hasSize(LayoutSampler.HEADER.split(",").length);
            assertThat(Integer.parseInt(r[7])).isLessThanOrEqualTo(Integer.parseInt(r[8]));   // price ≤ budget
            assertThat(Integer.parseInt(r[17])).isBetween(0, 50);                            // waves
        }
        assertThat(LayoutSampler.solverWeights(2, 6)).containsExactly("PROFILE_S1_S3", "PROFILE_S1_S5");
    }

    @Test
    void d6SeedsHaveTheirOwnSplitsAndLeaveD1Unchanged() {
        assertThat(ScenarioGenerator.split(1)).isEqualTo("train");
        assertThat(ScenarioGenerator.split(4)).isEqualTo("test");
        assertThat(ScenarioGenerator.split(7)).isEqualTo("train-ext");
        assertThat(ScenarioGenerator.split(13)).isEqualTo("test2");
        assertThat(ScenarioGenerator.split(99)).isEqualTo("extra");
        assertThat(ScenarioGenerator.SPLIT).hasSize(5);
    }
}
