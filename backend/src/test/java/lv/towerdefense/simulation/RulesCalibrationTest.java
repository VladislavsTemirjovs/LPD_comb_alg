package lv.towerdefense.simulation;

import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.WaveRules;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.solver.DefensePlanFactory;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SIM3b: rules r1-0.2 = r1-0.1 with the calibrated wave HP growth. Calibration (local/CalibrateBalance.java):
 * largest hpGrowthPerWave on a 0.001 grid for which the best layout found on XS (budget 300, 4 towers) completes at
 * least 45 waves; 0.011 → 45 waves, 0.012 → 44. The search is a heuristic, so this test only pins the found layout.
 */
class RulesCalibrationTest {

    private static final List<String> CALIBRATED_LAYOUT =
            List.of("c0-3/cannon", "c4-5/archer", "c5-5/magic", "c6-5/archer");

    @Test
    void r1_0_2ChangesOnlyTheWaveHpGrowth() {
        GameRules r1 = ScenarioLoader.loadRules("r1-0.1");
        GameRules r2 = ScenarioLoader.loadRules("r1-0.2");
        assertThat(r2.version()).isEqualTo("r1-0.2");
        assertThat(r2.waves().hpGrowthPerWave()).isEqualTo(0.011);
        WaveRules w = r1.waves();
        WaveRules expected = new WaveRules(w.waves(), w.countBase(), w.countDivisor(), 0.011, w.intervalStart(),
                w.intervalStep(), w.intervalMin(), w.composition(), w.pauseBetweenWaves());
        assertThat(new GameRules("r1-0.2", r1.baseHp(), r1.tickSeconds(), r1.towerTypes(), r1.enemyTypes(), expected,
                r1.defaultTargeting())).isEqualTo(r2);
    }

    @Test
    void xsUsesR1_0_2AndTheCalibratedLayoutReachesWave45() {
        Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
        assertThat(xs.rules().version()).isEqualTo("r1-0.2");
        List<TowerOption> layout = DefensePlanFactory.fromScenario(xs).getTowerOptions().stream()
                .filter(o -> CALIBRATED_LAYOUT.contains(o.getId())).toList();
        assertThat(layout).hasSize(4);
        assertThat(layout.stream().mapToInt(TowerOption::getPrice).sum()).isLessThanOrEqualTo(xs.budget());
        BattleResult r = new BattleSimulator(xs, layout).runFullBattle(false);
        assertThat(r.wavesCompleted()).isEqualTo(45);
        assertThat(r.survived()).isFalse();
        // the empty layout does not depend on enemy HP: the base still falls in wave 12
        assertThat(new BattleSimulator(xs).runFullBattle(false).wavesCompleted()).isEqualTo(11);
        // under r1-0.1 the same layout falls much earlier
        Scenario old = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");
        List<TowerOption> oldLayout = DefensePlanFactory.fromScenario(old).getTowerOptions().stream()
                .filter(o -> CALIBRATED_LAYOUT.contains(o.getId())).toList();
        assertThat(new BattleSimulator(old, oldLayout).runFullBattle(false).wavesCompleted()).isLessThan(30);
    }
}
