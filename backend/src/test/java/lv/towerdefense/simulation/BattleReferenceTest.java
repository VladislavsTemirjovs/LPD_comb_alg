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
import static org.assertj.core.api.Assertions.within;

/**
 * SIM2 cross-check: XS battles with towers against an independent Python re-implementation of the R1 rules (scratch
 * {@code sim2_ref.py}, rounding half up like {@link Math#round}). Counts must be equal, useful damage within 1e-6.
 * Wave 50 contains a spawn at exactly tick 232.5 (11.625 s / 0.05 s): it spawns at tick 233.
 */
class BattleReferenceTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");

    private TowerOption t(int x, int y, String typeId) {
        TowerType type = xs.towerTypes().stream().filter(tt -> tt.id().equals(typeId)).findFirst().orElseThrow();
        return TowerOption.of(new BuildableCell("c" + x + "-" + y, x, y), type, OptionMetrics.NONE);
    }

    /** EQUAL_IMPLEMENTED optimum of R2. */
    private List<TowerOption> equalLayout() {
        return List.of(t(3, 3, "cannon"), t(4, 3, "cannon"), t(3, 5, "archer"), t(5, 5, "archer"));
    }

    private List<TowerOption> mixedLayout() {
        return List.of(t(3, 3, "magic"), t(4, 3, "ice"), t(3, 5, "archer"), t(4, 5, "cannon"));
    }

    @Test
    void equalLayoutFullBattle() {
        BattleResult r = new BattleSimulator(xs, equalLayout()).runFullBattle(false);
        assertThat(r.wavesCompleted()).isEqualTo(25);
        assertThat(r.baseDamageTaken()).isEqualTo(101);
        assertThat(r.enemiesLeaked()).isEqualTo(35);
        assertThat(r.enemiesKilled()).isEqualTo(289);
        assertThat(r.usefulDamageDealt()).isCloseTo(37272.257021, within(1e-6));
        assertThat(r.waves().getLast().endTick()).isEqualTo(16540);
        assertThat(r.towers()).extracting(TowerStatsResult::towerId, TowerStatsResult::shots, TowerStatsResult::kills)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("c3-3/cannon", 445, 89),
                        org.assertj.core.groups.Tuple.tuple("c3-5/archer", 587, 39),
                        org.assertj.core.groups.Tuple.tuple("c4-3/cannon", 427, 111),
                        org.assertj.core.groups.Tuple.tuple("c5-5/archer", 721, 50));
    }

    @Test
    void equalLayoutIndependentWaves() {
        BattleSimulator sim = new BattleSimulator(xs, equalLayout());
        check(sim.runIndependentWave(10, false), 0, 0, 11, 862.4, 400);
        check(sim.runIndependentWave(25, false), 15, 5, 13, 2687.298078, 997);
        check(sim.runIndependentWave(50, false), 43, 24, 7, 3648.272579, 981);
    }

    @Test
    void mixedLayoutWithMagicAndIce() {
        BattleSimulator sim = new BattleSimulator(xs, mixedLayout());
        BattleResult full = sim.runFullBattle(false);
        assertThat(full.wavesCompleted()).isEqualTo(23);
        assertThat(full.baseDamageTaken()).isEqualTo(103);
        assertThat(full.enemiesLeaked()).isEqualTo(46);
        assertThat(full.enemiesKilled()).isEqualTo(242);
        assertThat(full.usefulDamageDealt()).isCloseTo(30994.423615, within(1e-6));
        assertThat(full.waves().getLast().endTick()).isEqualTo(15124);
        assertThat(full.towers()).extracting(TowerStatsResult::shots).containsExactly(560, 663, 409, 387);
        check(sim.runIndependentWave(10, false), 0, 0, 11, 862.4, 398);
        check(sim.runIndependentWave(25, false), 24, 12, 6, 2281.146834, 1045);
        check(sim.runIndependentWave(50, false), 47, 28, 3, 2437.5, 1005);
    }

    @Test
    void battlesAreReproducible() {
        BattleSimulator sim = new BattleSimulator(xs, mixedLayout());
        assertThat(sim.runFullBattle(true)).isEqualTo(sim.runFullBattle(true));
        // tower order in the input does not matter (simulated in option-id order)
        var reversed = new java.util.ArrayList<>(mixedLayout());
        java.util.Collections.reverse(reversed);
        assertThat(new BattleSimulator(xs, reversed).runFullBattle(false))
                .isEqualTo(sim.runFullBattle(false));
    }

    private static void check(BattleResult r, int damage, int leaked, int killed, double useful, long end) {
        assertThat(r.baseDamageTaken()).isEqualTo(damage);
        assertThat(r.enemiesLeaked()).isEqualTo(leaked);
        assertThat(r.enemiesKilled()).isEqualTo(killed);
        assertThat(r.usefulDamageDealt()).isCloseTo(useful, within(1e-6));
        assertThat(r.waves().getFirst().endTick()).isEqualTo(end);
    }
}
