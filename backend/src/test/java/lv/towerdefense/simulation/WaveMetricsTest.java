package lv.towerdefense.simulation;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** SIM3: independent representative waves as E_w inputs. Reference numbers from the Python re-implementation. */
class WaveMetricsTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");

    private TowerOption t(int x, int y, String typeId) {
        TowerType type = xs.towerTypes().stream().filter(tt -> tt.id().equals(typeId)).findFirst().orElseThrow();
        return TowerOption.of(new BuildableCell("c" + x + "-" + y, x, y), type, OptionMetrics.NONE);
    }

    private List<TowerOption> equalLayout() {
        return List.of(t(3, 3, "cannon"), t(4, 3, "cannon"), t(3, 5, "archer"), t(5, 5, "archer"));
    }

    @Test
    void representativeWavesAreTenTwentyFiveThirtyFiveFifty() {
        assertThat(BattleSimulator.REPRESENTATIVE_WAVES).containsExactly(10, 25, 35, 50);
    }

    @Test
    void withoutTowersEveryEnemyLeaksAndEffectivenessIsZero() {
        BattleSimulator sim = new BattleSimulator(xs);
        List<WaveMetrics> m = sim.evaluateWaves(BattleSimulator.REPRESENTATIVE_WAVES);
        assertThat(m).extracting(WaveMetrics::enemies).containsExactly(11, 18, 23, 31);
        assertThat(m).extracting(WaveMetrics::potentialLeakDamage).containsExactly(11, 30, 40, 50);
        assertThat(m).extracting(WaveMetrics::totalSpawnedHp).usingElementComparator(
                (a, b) -> Math.abs(a - b) < 1e-9 ? 0 : Double.compare(a, b))
                .containsExactly(862.4, 3855.2, 6460.0, 10303.1);
        for (WaveMetrics w : m) {
            assertThat(w.baseDamage()).isEqualTo(w.potentialLeakDamage());
            assertThat(w.leaked()).isEqualTo(w.enemies());
            assertThat(w.preventedFraction()).isZero();
            assertThat(w.usefulFraction()).isZero();
            assertThat(WaveEffectiveness.INITIAL.of(w)).isZero();
        }
    }

    @Test
    void layoutMetricsMatchTheReference() {
        List<WaveMetrics> m = new BattleSimulator(xs, equalLayout()).evaluateWaves(BattleSimulator.REPRESENTATIVE_WAVES);
        // wave 10: everything killed -> E = 1
        assertThat(m.get(0).baseDamage()).isZero();
        assertThat(m.get(0).killed()).isEqualTo(11);
        assertThat(m.get(0).ticks()).isEqualTo(401);
        assertThat(WaveEffectiveness.INITIAL.of(m.get(0))).isCloseTo(1.0, within(1e-12));
        check(m.get(1), 15, 5, 13, 2687.298078, 998);
        check(m.get(2), 29, 13, 10, 3072.158523, 1032);
        check(m.get(3), 43, 24, 7, 3648.272579, 982);
        WaveMetrics w25 = m.get(1);
        assertThat(w25.preventedFraction()).isEqualTo(0.5);   // (30 - 15) / 30
        assertThat(WaveEffectiveness.INITIAL.of(w25))
                .isCloseTo(0.7 * 0.5 + 0.3 * 2687.298078 / 3855.2, within(1e-9));
    }

    @Test
    void metricsAgreeWithTheRecordedRun() {
        BattleSimulator sim = new BattleSimulator(xs, equalLayout());
        BattleResult run = sim.runIndependentWave(35, true);
        WaveMetrics m = sim.evaluateWave(35);
        assertThat(m.baseDamage()).isEqualTo(run.baseDamageTaken());
        assertThat(m.killed()).isEqualTo(run.enemiesKilled());
        assertThat(m.usefulDamage()).isEqualTo(run.usefulDamageDealt());
        assertThat(m.ticks()).isEqualTo(run.ticks());
    }

    @Test
    void effectivenessWeightsPreventedAndUsefulDamage() {
        WaveMetrics m = new WaveMetrics(1, 4, 200, 10, 4, 2, 2, 50, 100);   // prevented 0.6, useful 0.25
        assertThat(new WaveEffectiveness(1).of(m)).isCloseTo(0.6, within(1e-12));
        assertThat(new WaveEffectiveness(0).of(m)).isCloseTo(0.25, within(1e-12));
        assertThat(new WaveEffectiveness(0.7).of(m)).isCloseTo(0.7 * 0.6 + 0.3 * 0.25, within(1e-12));
        assertThatThrownBy(() -> new WaveEffectiveness(1.5)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WaveEffectiveness(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        // empty wave: zero outcomes, no division by zero
        WaveMetrics empty = new WaveMetrics(1, 0, 0, 0, 0, 0, 0, 0, 1);
        assertThat(WaveEffectiveness.INITIAL.of(empty)).isZero();
    }

    @Test
    void wavesOutsideTheScheduleAreRejected() {
        BattleSimulator sim = new BattleSimulator(xs);
        assertThatThrownBy(() -> sim.evaluateWave(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> sim.evaluateWave(51)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("1..50");
    }

    private static void check(WaveMetrics m, int damage, int leaked, int killed, double useful, long ticks) {
        assertThat(m.baseDamage()).isEqualTo(damage);
        assertThat(m.leaked()).isEqualTo(leaked);
        assertThat(m.killed()).isEqualTo(killed);
        assertThat(m.usefulDamage()).isCloseTo(useful, within(1e-6));
        assertThat(m.ticks()).isEqualTo(ticks);
    }
}
