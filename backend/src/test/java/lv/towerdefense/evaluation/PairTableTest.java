package lv.towerdefense.evaluation;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * B8a — sparse pair interaction table for S8. Tables are taken from {@link PairTableCache} (RAM), so the XS tables
 * are simulated once for the whole class.
 */
class PairTableTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
    private final DefensePlan plan = DefensePlanFactory.fromScenario(xs);
    private final WaveTable waves = WaveTableCache.get(xs, plan.getTowerOptions(), WaveEffectiveness.INITIAL, null).table();

    private PairTable table(boolean full) {
        return PairTableCache.get(xs, plan.getTowerOptions(), waves, WaveEffectiveness.INITIAL, full, null).table();
    }

    private TowerOption option(String id) {
        return plan.getTowerOptions().stream().filter(o -> o.getId().equals(id)).findFirst().orElseThrow();
    }

    private static PairTable.Pair pair(PairTable t, String a, String b) {
        return t.pairs().stream().filter(p -> p.a().equals(a) && p.b().equals(b) || p.a().equals(b) && p.b().equals(a))
                .findFirst().orElse(null);
    }

    @Test
    void emptyLayoutHasZeroEffectivenessSoInteractionIsPlainInclusionExclusion() {
        BattleSimulator none = new BattleSimulator(xs, List.of());
        for (int w : waves.waves()) {
            assertThat(WaveEffectiveness.INITIAL.of(none.evaluateWave(w))).isZero();
        }
        PairTable.Pair p = pair(table(false), "c6-7/archer", "c7-7/cannon");
        assertThat(p).isNotNull();
        TowerOption x = option(p.a()), y = option(p.b());
        double s8 = 0;
        for (int k = 0; k < waves.waves().size(); k++) {
            int w = waves.waves().get(k);
            double eij = WaveEffectiveness.INITIAL.of(new BattleSimulator(xs, List.of(x, y)).evaluateWave(w));
            double ei = WaveEffectiveness.INITIAL.of(new BattleSimulator(xs, List.of(x)).evaluateWave(w));
            double ej = WaveEffectiveness.INITIAL.of(new BattleSimulator(xs, List.of(y)).evaluateWave(w));
            assertThat(p.interactionPpm().get(k)).as("wave " + w).isEqualTo(PairTable.roundPpm(eij - ei - ej));
            s8 += 0.25 * (eij - ei - ej);
        }
        assertThat(p.s8Ppm()).isEqualTo(PairTable.roundPpm(s8));
    }

    @Test
    void gapIsSlowDurationTimesFastestEnemy() {
        // ice slow 2 s, fastest enemy 1.8 cells/s -> ceil(3.6) = 4 cells
        assertThat(PairTable.gapCells(xs)).isEqualTo(4);
        assertThat(PairTable.equalBeta(4)).containsExactly(0.25, 0.25, 0.25, 0.25);
    }

    @Test
    void candidateRulesOverlapSequentialAndExclusions() {
        Set<Integer> a = Set.of(1, 2, 3), b = Set.of(3, 4), c = Set.of(9);
        List<int[]> sa = java.util.Collections.singletonList(new int[]{0, 5});
        List<int[]> sb = java.util.Collections.singletonList(new int[]{5, 8});
        List<int[]> near = java.util.Collections.singletonList(new int[]{8, 10});    // 2 cells after sa ends
        List<int[]> far = java.util.Collections.singletonList(new int[]{11, 12});    // 5 cells after sa ends
        List<int[]> off = java.util.Collections.singletonList(null);                  // not on this route
        assertThat(PairTable.reasons(a, b, sa, sb, 4)).isEqualTo(PairTable.OVERLAP);
        assertThat(PairTable.reasons(a, c, sa, near, 4)).isEqualTo(PairTable.SEQUENTIAL);
        assertThat(PairTable.reasons(a, c, sa, far, 4)).isZero();
        assertThat(PairTable.reasons(a, c, sa, off, 4)).isZero();
        assertThat(PairTable.reasons(a, c, sa, far, 0)).isZero();
        // in the real table: no same-cell pair and no pair over budget
        for (PairTable.Pair p : table(false).pairs()) {
            TowerOption x = option(p.a()), y = option(p.b());
            assertThat(x.getCell().id()).isNotEqualTo(y.getCell().id());
            assertThat(x.getPrice() + y.getPrice()).isLessThanOrEqualTo(xs.budget());
            assertThat(p.reasons()).isPositive();
        }
    }

    @Test
    void sparseIsASubsetOfFullWithTheSameValues() {
        PairTable sparse = table(false), full = table(true);
        // 164 options on 41 cells: C(164,2) − 41·C(4,2) = 13 120 distinct-cell pairs, all within budget 300
        assertThat(full.allPairs()).isEqualTo(13_120);
        assertThat(full.pairs()).hasSize(13_120);
        assertThat(sparse.allPairs()).isEqualTo(13_120);
        assertThat(sparse.pairs().size()).isLessThan(full.pairs().size());
        Map<String, Integer> f = full.s8ByKey();
        Set<String> keys = new HashSet<>();
        for (PairTable.Pair p : sparse.pairs()) {
            assertThat(f.get(p.a() + "|" + p.b())).isEqualTo(p.s8Ppm());
            keys.add(p.a() + "|" + p.b());
        }
        assertThat(keys).hasSize(sparse.pairs().size());
        assertThat(sparse.signature()).isNotEqualTo(full.signature());
        assertThat(sparse.waveSignature()).isEqualTo(waves.signature());
    }

    @Test
    void signatureDependsOnTheBudgetBecauseItSelectsTheCandidates() {
        // C3: a budget override must not reuse a pair table computed for another budget
        List<Double> beta = PairTable.equalBeta(4);
        String b300 = PairTable.signature(waves.signature(), false, 4, beta, 300);
        assertThat(PairTable.signature(waves.signature(), false, 4, beta, 300)).isEqualTo(b300);
        assertThat(PairTable.signature(waves.signature(), false, 4, beta, 150)).isNotEqualTo(b300);
        assertThat(table(false).signature()).isEqualTo(b300);   // XS budget 300, gap 4
    }

    @Test
    void controlledPositiveAndNegativePairs() {
        PairTable full = table(true);
        // two cannons next to each other at the first bend: redundant splash, strongly negative in wave 10
        PairTable.Pair redundant = pair(full, "c1-3/cannon", "c2-3/cannon");
        assertThat(redundant.s8Ppm()).isNegative();
        assertThat(redundant.interactionPpm().getFirst()).isLessThan(-400_000);
        // archer + cannon near the base: together they finish enemies neither kills alone
        PairTable.Pair complementary = pair(full, "c6-7/archer", "c7-7/cannon");
        assertThat(complementary.s8Ppm()).isGreaterThan(200_000);
        assertThat(complementary.reasons()).isEqualTo(PairTable.OVERLAP);
    }

    @Test
    void fileCacheRoundTrip(@TempDir Path dir) {
        PairTableCache.clearMemory();
        var first = PairTableCache.get(xs, plan.getTowerOptions(), waves, WaveEffectiveness.INITIAL, false, dir);
        assertThat(first.info().source()).isEqualTo(WaveTableCache.Source.COMPUTED);
        assertThat(Path.of(first.info().file())).exists();
        PairTableCache.clearMemory();
        var second = PairTableCache.get(xs, plan.getTowerOptions(), waves, WaveEffectiveness.INITIAL, false, dir);
        assertThat(second.info().source()).isEqualTo(WaveTableCache.Source.FILE);
        assertThat(second.table()).isEqualTo(first.table());
        assertThat(first.info().simulations()).isEqualTo(first.table().pairs().size() * 4);
    }

    @Test
    void computationIsDeterministic() {
        PairTable a = PairTable.compute(xs, plan.getTowerOptions(), waves, WaveEffectiveness.INITIAL, false);
        assertThat(a.pairs()).isEqualTo(table(false).pairs());
    }
}
