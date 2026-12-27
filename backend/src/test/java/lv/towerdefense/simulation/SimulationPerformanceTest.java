package lv.towerdefense.simulation;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SIM3 performance smoke test: the simulator runs much faster than real time. The bound is deliberately loose (shared
 * CI machines); measured times are printed for the progress log. Not a benchmark.
 */
class SimulationPerformanceTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");

    private TowerOption t(int x, int y, String typeId) {
        TowerType type = xs.towerTypes().stream().filter(tt -> tt.id().equals(typeId)).findFirst().orElseThrow();
        return TowerOption.of(new BuildableCell("c" + x + "-" + y, x, y), type, OptionMetrics.NONE);
    }

    @Test
    void fullBattlesAndRepresentativeWavesRunFasterThanRealTime() {
        BattleSimulator sim = new BattleSimulator(xs,
                List.of(t(3, 3, "magic"), t(4, 3, "ice"), t(3, 5, "archer"), t(4, 5, "cannon")));
        for (int i = 0; i < 20; i++) {   // warm-up (JIT)
            sim.runFullBattle(false);
        }
        int runs = 50;
        long t0 = System.nanoTime();
        long ticks = 0;
        for (int i = 0; i < runs; i++) {
            ticks += sim.runFullBattle(false).ticks();
        }
        double fullMs = (System.nanoTime() - t0) / 1e6 / runs;
        t0 = System.nanoTime();
        for (int i = 0; i < runs; i++) {
            sim.evaluateWaves(BattleSimulator.REPRESENTATIVE_WAVES);
        }
        double wavesMs = (System.nanoTime() - t0) / 1e6 / runs;
        double simulatedSeconds = ticks / (double) runs * xs.rules().tickSeconds();
        System.out.printf(Locale.ROOT, "PERF full battle %.3f ms (%.0f simulated s), 4 representative waves %.3f ms%n",
                fullMs, simulatedSeconds, wavesMs);
        // > 1000x real time with a wide margin: a 750 s battle in well under 0.75 s
        assertThat(fullMs).isLessThan(simulatedSeconds);
        assertThat(wavesMs).isLessThan(fullMs * 2 + 50);
    }
}
