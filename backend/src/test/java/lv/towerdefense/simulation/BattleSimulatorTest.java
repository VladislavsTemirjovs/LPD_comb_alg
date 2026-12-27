package lv.towerdefense.simulation;

import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.WaveRules;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * SIM1: spawning, movement, leaks, base HP and the 50-wave lifecycle, without towers. Expected numbers come from an
 * independent Python re-implementation (scratch {@code sim_ref.py}) unless derived inline.
 */
class BattleSimulatorTest {

    private static final GameRules R1 = ScenarioLoader.loadRules("r1-0.1");
    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");

    /** Straight route of {@code cells} cells along y = 0, rules r1-0.1 with another base HP / waves. */
    private static Scenario line(int cells, GameRules rules) {
        List<Position> route = new ArrayList<>();
        for (int x = 0; x < cells; x++) {
            route.add(new Position(x, 0));
        }
        GameMap map = GameMap.derive(cells, 2, List.of(), List.of(new Route("r", route)));
        return new Scenario("line", "line", map, rules.towerTypes(), 100, 1, rules.defaultTargeting(), rules,
                RouteAssignment.ROUND_ROBIN);
    }

    /** One enemy type, constant waves of {@code count} enemies. */
    private static GameRules simpleRules(int baseHp, double speed, int leak, int count, double interval) {
        var enemy = new EnemyType("e", "E", 10, speed, 0, leak, 1);
        // count + floor(n / 1000) = count for waves 1..3; interval constant
        var waves = new WaveRules(3, count, 1000, 0, interval, 0, interval,
                List.of(new WaveRules.EnemyWeight("e", 1)), 1.0);
        return new GameRules("test", baseHp, 0.05, R1.towerTypes(), List.of(enemy), waves, Map.of());
    }

    @Test
    void enemyMovesInItsSpawnTickAndLeaksWhenItReachesTheBase() {
        // route length 4 cells, speed 1 -> 0.05 per tick -> 80 moves -> leaks in tick 79
        var sim = new BattleSimulator(line(5, simpleRules(100, 1.0, 3, 1, 1.0)));
        BattleResult r = sim.runIndependentWave(1, true);
        assertThat(r.enemiesSpawned()).isEqualTo(1);
        assertThat(r.enemiesLeaked()).isEqualTo(1);
        assertThat(r.baseDamageTaken()).isEqualTo(3);
        assertThat(r.baseHpRemaining()).isEqualTo(97);
        assertThat(r.waves().getFirst().endTick()).isEqualTo(79);
        SimEvent leak = r.events().stream().filter(e -> e.type() == SimEvent.Type.LEAK).findFirst().orElseThrow();
        assertThat(leak.tick()).isEqualTo(79);
        assertThat(leak.time()).isCloseTo(3.95, within(1e-12));
        assertThat(leak.x()).isEqualTo(4.0);
        assertThat(leak.value()).isEqualTo(97);
    }

    @Test
    void spawnTicksAreRoundedSpawnTimes() {
        // interval 0.43 s -> spawn times 0, 0.43, 0.86 -> ticks 0, 9 (8.6), 17 (17.2)
        var sim = new BattleSimulator(line(3, simpleRules(100, 1.0, 1, 3, 0.43)));
        List<Long> spawnTicks = sim.runIndependentWave(1, true).events().stream()
                .filter(e -> e.type() == SimEvent.Type.SPAWN).map(SimEvent::tick).toList();
        assertThat(spawnTicks).containsExactly(0L, 9L, 17L);
    }

    @Test
    void xsWaveOneMatchesTheIndependentReference() {
        // 6 normal enemies, 1.2 s apart, route length 22, speed 1 -> leaks at 439, 463, ..., 559
        BattleResult r = new BattleSimulator(xs).runIndependentWave(1, true);
        assertThat(r.enemiesLeaked()).isEqualTo(6);
        assertThat(r.baseDamageTaken()).isEqualTo(6);
        assertThat(r.events().stream().filter(e -> e.type() == SimEvent.Type.LEAK).map(SimEvent::tick))
                .containsExactly(439L, 463L, 487L, 511L, 535L, 559L);
    }

    @Test
    void independentWaveContinuesAfterTheBaseHpDropsBelowZero() {
        // 6 enemies with leak 30 = 180 damage on a 100 HP base: the wave keeps going below 0
        BattleResult big = new BattleSimulator(line(4, simpleRules(100, 2.0, 30, 6, 0.5))).runIndependentWave(1, false);
        assertThat(big.enemiesLeaked()).isEqualTo(6);
        assertThat(big.baseDamageTaken()).isEqualTo(180);
        assertThat(big.baseHpRemaining()).isEqualTo(-80);
        assertThat(big.survived()).isFalse();
        assertThat(big.wavesCompleted()).isEqualTo(1);
        // XS wave 50 without towers: 14 normal + 7 fast + 7 armored x2 + 3 tank x5 = 50 damage
        BattleResult w50 = new BattleSimulator(xs).runIndependentWave(50, false);
        assertThat(w50.baseDamageTaken()).isEqualTo(14 + 7 + 14 + 15);
        assertThat(w50.enemiesSpawned()).isEqualTo(31);
    }

    @Test
    void fullBattleStopsImmediatelyWhenTheBaseIsDestroyed() {
        // no towers: independent reference -> base reaches 0 HP in wave 12 at tick 7615, waves 1..11 completed
        BattleResult r = new BattleSimulator(xs).runFullBattle(true);
        assertThat(r.mode()).isEqualTo(BattleResult.Mode.FULL_BATTLE);
        assertThat(r.wavesCompleted()).isEqualTo(11);
        assertThat(r.baseHpRemaining()).isZero();
        assertThat(r.baseDamageTaken()).isEqualTo(100);
        assertThat(r.survived()).isFalse();
        WaveResult last = r.waves().getLast();
        assertThat(last.wave()).isEqualTo(12);
        assertThat(last.completed()).isFalse();
        assertThat(last.endTick()).isEqualTo(7615);
        assertThat(r.events().getLast().type()).isEqualTo(SimEvent.Type.BASE_DESTROYED);
        assertThat(r.events().getLast().tick()).isEqualTo(7615);
        // first waves and their start ticks: next wave starts end + 1 + 40 pause ticks
        assertThat(r.waves().get(0).endTick()).isEqualTo(559);
        assertThat(r.waves().get(1).startTick()).isEqualTo(600);
        assertThat(r.waves().get(1).endTick()).isEqualTo(1181);
        assertThat(r.waves().get(10).startTick()).isEqualTo(6486);
    }

    @Test
    void fullBattleRunsAllFiftyWavesWhenTheBaseSurvives() {
        GameRules strong = new GameRules("strong", 100_000, R1.tickSeconds(), R1.towerTypes(), R1.enemyTypes(),
                R1.waves(), R1.defaultTargeting());
        Scenario s = new Scenario(xs.id(), xs.name(), xs.map(), xs.towerTypes(), xs.budget(), xs.maxTowers(),
                xs.targeting(), strong, xs.routeAssignment());
        BattleResult r = new BattleSimulator(s).runFullBattle(false);
        assertThat(r.wavesCompleted()).isEqualTo(50);
        assertThat(r.waves()).hasSize(50).allMatch(WaveResult::completed);
        // sum over n of 6 + floor(n/2) = 300 + 625
        assertThat(r.enemiesSpawned()).isEqualTo(925);
        assertThat(r.enemiesLeaked()).isEqualTo(925);
        assertThat(r.baseHpRemaining()).isEqualTo(98_576);
        assertThat(r.waves().getLast().startTick()).isEqualTo(44_555);
        assertThat(r.waves().getLast().endTick()).isEqualTo(45_536);
        assertThat(r.events()).isEmpty();
    }

    @Test
    void enemiesFollowTheirAssignedRouteOnMergingRoutes() {
        Scenario v = ScenarioLoader.load(getClass().getResourceAsStream("/scenarios/test-two-routes.json"));
        BattleSimulator sim = new BattleSimulator(v);
        // SHARES north 2 : west 1 -> north, west, north, north, west, north
        BattleResult r = sim.runIndependentWave(1, true);
        assertThat(r.events().stream().filter(e -> e.type() == SimEvent.Type.SPAWN).map(SimEvent::routeId))
                .containsExactly("north", "west", "north", "north", "west", "north");
        // spawn positions are the route entries
        var spawns = r.events().stream().filter(e -> e.type() == SimEvent.Type.SPAWN).toList();
        assertThat(spawns.get(0).x()).isEqualTo(0.0);
        assertThat(spawns.get(0).y()).isEqualTo(1.0);
        assertThat(spawns.get(1).y()).isEqualTo(6.0);
        // both routes leak at the single base (7,7); north is 13 long (260 moves), west 8 (160 moves)
        var leaks = r.events().stream().filter(e -> e.type() == SimEvent.Type.LEAK).toList();
        assertThat(leaks).allMatch(e -> e.x() == 7.0 && e.y() == 7.0);
        assertThat(leaks.stream().filter(e -> e.enemyId() == 0).findFirst().orElseThrow().tick()).isEqualTo(259);
        assertThat(leaks.stream().filter(e -> e.enemyId() == 1).findFirst().orElseThrow().tick()).isEqualTo(24 + 159);
        // full battle reference (sim_ref.py): base destroyed in wave 12 at tick 5367
        BattleResult full = sim.runFullBattle(false);
        assertThat(full.wavesCompleted()).isEqualTo(11);
        assertThat(full.waves().getLast().endTick()).isEqualTo(5367);
    }

    @Test
    void runsAreReproducible() {
        BattleSimulator sim = new BattleSimulator(xs);
        assertThat(sim.runFullBattle(true)).isEqualTo(sim.runFullBattle(true));
        assertThat(new BattleSimulator(xs).runIndependentWave(25, true)).isEqualTo(sim.runIndependentWave(25, true));
    }

    @Test
    void eventsAreOrderedAndOnlyRecordedOnRequest() {
        BattleResult r = new BattleSimulator(xs).runIndependentWave(25, true);
        assertThat(r.events().getFirst().type()).isEqualTo(SimEvent.Type.WAVE_START);
        assertThat(r.events().getLast().type()).isEqualTo(SimEvent.Type.WAVE_END);
        for (int i = 1; i < r.events().size(); i++) {
            assertThat(r.events().get(i).tick()).isGreaterThanOrEqualTo(r.events().get(i - 1).tick());
        }
        assertThat(r.events().stream().filter(e -> e.type() == SimEvent.Type.SPAWN)).hasSize(18);
        assertThat(new BattleSimulator(xs).runIndependentWave(25, false).events()).isEmpty();
    }

    @Test
    void scenarioWithoutRulesCannotBeSimulated() {
        Scenario bare = new Scenario("b", "b", xs.map(), xs.towerTypes(), 100, 1);
        assertThatThrownBy(() -> new BattleSimulator(bare)).isInstanceOf(IllegalArgumentException.class);
    }
}
