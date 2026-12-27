package lv.towerdefense.simulation;

import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

class WaveGeneratorTest {

    private static final GameRules R1 = ScenarioLoader.loadRules("r1-0.1");
    private static final List<Route> ONE = List.of(new Route("main", List.of(new Position(0, 0), new Position(1, 0))));
    private static final List<Route> TWO = List.of(
            new Route("a", List.of(new Position(0, 0), new Position(1, 0))),
            new Route("b", List.of(new Position(1, 1), new Position(1, 0))));

    private static WavePlan wave(int n) {
        return WaveGenerator.generate(R1, ONE, RouteAssignment.ROUND_ROBIN, n);
    }

    @Test
    void countHpAndIntervalFollowTheR1Formulas() {
        assertThat(wave(1).spawns()).hasSize(6);
        assertThat(wave(25).spawns()).hasSize(18);
        assertThat(wave(50).spawns()).hasSize(31);
        assertThat(wave(50).hpMultiplier()).isCloseTo(3.94, within(1e-12));
        assertThat(wave(1).interval()).isCloseTo(1.2, within(1e-12));
        // 1.2 - 0.015 * 49 = 0.465 (still above the 0.4 floor)
        assertThat(wave(50).interval()).isCloseTo(0.465, within(1e-12));
        assertThat(wave(1).spawns().get(1).spawnTime()).isCloseTo(1.2, within(1e-12));
        // a tank in wave 50 has 300 x 3.94 hp
        assertThat(wave(50).spawns()).filteredOn(s -> s.type().id().equals("tank"))
                .allSatisfy(s -> assertThat(s.maxHp()).isCloseTo(1182.0, within(1e-9)));
    }

    @Test
    void typesUnlockAtTheirFirstWaveAndCountsUseLargestRemainder() {
        assertThat(wave(1).composition()).containsExactly(Map.entry("normal", 6));
        assertThat(wave(4).composition()).containsOnlyKeys("normal");
        // wave 5: N = 8, weights 4:2 -> 5.33 / 2.67 -> 5 + 2, remainder seat to fast
        assertThat(wave(5).composition()).containsExactly(Map.entry("normal", 5), Map.entry("fast", 3));
        // wave 20: N = 16, 4:2:2:1 -> 7.11 3.56 3.56 1.78 -> 7 3 3 1, two seats: tank (.78), fast (.56, earlier)
        assertThat(wave(20).composition()).containsExactly(Map.entry("normal", 7), Map.entry("fast", 4),
                Map.entry("armored", 3), Map.entry("tank", 2));
        // wave 50: N = 31 -> 13.78 6.89 6.89 3.44 -> 13 6 6 3, three seats: fast, armored, normal
        assertThat(wave(50).composition()).containsExactly(Map.entry("normal", 14), Map.entry("fast", 7),
                Map.entry("armored", 7), Map.entry("tank", 3));
    }

    @Test
    void typesTakeTurnsInsteadOfComingInBlocks() {
        assertThat(wave(5).spawns()).extracting(s -> s.type().id())
                .containsExactly("normal", "fast", "normal", "fast", "normal", "fast", "normal", "normal");
        assertThat(wave(20).spawns().subList(0, 4)).extracting(s -> s.type().id())
                .containsExactly("normal", "fast", "armored", "tank");
    }

    @Test
    void roundRobinAlternatesRoutes() {
        WavePlan p = WaveGenerator.generate(R1, TWO, RouteAssignment.ROUND_ROBIN, 1);
        assertThat(p.spawns()).extracting(SpawnPlan::routeId).containsExactly("a", "b", "a", "b", "a", "b");
    }

    @Test
    void sharesGiveExactProportionsInterleaved() {
        var shares = new RouteAssignment(RouteAssignment.Mode.SHARES, Map.of("a", 2, "b", 1));
        WavePlan p = WaveGenerator.generate(R1, TWO, shares, 1);
        assertThat(p.spawns()).extracting(SpawnPlan::routeId).containsExactly("a", "b", "a", "a", "b", "a");
        var onlyB = new RouteAssignment(RouteAssignment.Mode.SHARES, Map.of("b", 1));
        assertThat(WaveGenerator.generate(R1, TWO, onlyB, 1).spawns()).allMatch(s -> s.routeId().equals("b"));
    }

    @Test
    void generationIsDeterministicAndWaveRangeIsChecked() {
        assertThat(wave(37)).isEqualTo(wave(37));
        assertThatThrownBy(() -> wave(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> wave(51)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void potentialLeakDamageSumsEnemyLeaks() {
        // wave 20: 7 normal x1 + 4 fast x1 + 3 armored x2 + 2 tank x5
        assertThat(wave(20).potentialLeakDamage()).isEqualTo(7 + 4 + 6 + 10);
    }
}
