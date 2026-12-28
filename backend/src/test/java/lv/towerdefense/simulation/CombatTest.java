package lv.towerdefense.simulation;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerType;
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
 * SIM2: tower mechanics on small hand-built scenarios. Straight route along y = 0 from x = 0 to x = 20 (length 20),
 * one enemy type {@code e} with the given hp / speed / armor, waves of {@code count} enemies {@code interval} apart.
 */
class CombatTest {

    private static final GameRules R1 = ScenarioLoader.loadRules("r1-0.1");
    private static final TowerType ARCHER = type("archer");
    private static final TowerType CANNON = type("cannon");
    private static final TowerType MAGIC = type("magic");
    private static final TowerType ICE = type("ice");

    private static TowerType type(String id) {
        return R1.towerTypes().stream().filter(t -> t.id().equals(id)).findFirst().orElseThrow();
    }

    private static Scenario line(double hp, double speed, double armor, int count, double interval,
                                 Map<String, TargetPriority> targeting) {
        List<Position> route = new ArrayList<>();
        for (int x = 0; x <= 20; x++) {
            route.add(new Position(x, 0));
        }
        var enemy = new EnemyType("e", "E", hp, speed, armor, 1, 1);
        var waves = new WaveRules(1, count, 1000, 0, interval, 0, interval, List.of(new WaveRules.EnemyWeight("e", 1)),
                2.0);
        var rules = new GameRules("t", 100, 0.05, R1.towerTypes(), List.of(enemy), waves, R1.defaultTargeting());
        GameMap map = GameMap.derive(21, 3, List.of(), List.of(new Route("r", route)));
        return new Scenario("line", "line", map, R1.towerTypes(), 1000, 4, targeting, rules,
                RouteAssignment.ROUND_ROBIN);
    }

    private static TowerOption tower(int x, int y, TowerType t) {
        return TowerOption.of(new BuildableCell("c" + x + "-" + y, x, y), t, OptionMetrics.NONE);
    }

    private static List<SimEvent> events(BattleResult r, SimEvent.Type type) {
        return r.events().stream().filter(e -> e.type() == type).toList();
    }

    @Test
    void armorReducesPhysicalDamageButNotMagic() {
        assertThat(Combat.afterArmor(12, 0.5)).isEqualTo(6.0);
        // one armored (50 %) enemy, 1000 hp so nothing dies: archer hits deal 6, magic hits 18
        var archer = new BattleSimulator(line(1000, 1, 0.5, 1, 1, Map.of()), List.of(tower(10, 1, ARCHER)))
                .runIndependentWave(1, true);
        assertThat(events(archer, SimEvent.Type.HIT)).isNotEmpty().allMatch(e -> e.value() == 6.0);
        var magic = new BattleSimulator(line(1000, 1, 0.5, 1, 1, Map.of()), List.of(tower(10, 1, MAGIC)))
                .runIndependentWave(1, true);
        assertThat(events(magic, SimEvent.Type.HIT)).isNotEmpty().allMatch(e -> e.value() == 18.0);
    }

    @Test
    void towerFiresEveryCooldownTicksWhileATargetIsInRange() {
        // archer cooldown 0.6 s = 12 ticks
        var r = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()), List.of(tower(10, 1, ARCHER)))
                .runIndependentWave(1, true);
        List<Long> shots = events(r, SimEvent.Type.SHOT).stream().map(SimEvent::tick).toList();
        assertThat(shots).hasSizeGreaterThan(3);
        for (int i = 1; i < shots.size(); i++) {
            assertThat(shots.get(i) - shots.get(i - 1)).isEqualTo(12L);
        }
        // first shot when the enemy enters the 2.5 range: x >= 10 - sqrt(2.5^2 - 1) = 7.709 -> distance after
        // k ticks = 0.05 k -> k = 155 moves -> tick 154
        assertThat(shots.getFirst()).isEqualTo(154L);
    }

    @Test
    void overkillIsNotUsefulDamage() {
        // 10 hp enemy, magic 18: useful 10, one kill, leak prevented 1
        var r = new BattleSimulator(line(10, 1, 0, 1, 1, Map.of()), List.of(tower(10, 1, MAGIC)))
                .runIndependentWave(1, false);
        assertThat(r.usefulDamageDealt()).isEqualTo(10.0);
        assertThat(r.enemiesKilled()).isEqualTo(1);
        assertThat(r.leakDamagePrevented()).isEqualTo(1);
        assertThat(r.towers().getFirst().kills()).isEqualTo(1);
    }

    @Test
    void projectileDisappearsWhenItsTargetDiesBeforeImpact() {
        // two archers symmetric to the route fire in the same tick; the first arrow kills the 12 hp enemy, the second
        // one (later in creation order) finds its target dead and disappears without effect
        TowerOption below = TowerOption.of(new BuildableCell("b10m1", 10, -1), ARCHER, OptionMetrics.NONE);
        var r = new BattleSimulator(line(12, 1, 0, 1, 1, Map.of()), List.of(tower(10, 1, ARCHER), below))
                .runIndependentWave(1, true);
        assertThat(events(r, SimEvent.Type.SHOT)).hasSize(2);
        assertThat(events(r, SimEvent.Type.HIT)).hasSize(1);
        assertThat(events(r, SimEvent.Type.PROJECTILE_EXPIRED)).hasSize(1)
                .allMatch(e -> e.towerId().equals("c10-1/archer"));
        assertThat(r.towers()).extracting(TowerStatsResult::towerId, TowerStatsResult::hits)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("b10m1/archer", 1),
                        org.assertj.core.groups.Tuple.tuple("c10-1/archer", 0));
    }

    @Test
    void projectileDisappearsWhenItsTargetLeaks() {
        // enemy at 1 cell per tick outruns the arrow (0.4 cell per tick) and reaches the base first
        var r = new BattleSimulator(line(1000, 20, 0, 1, 1, Map.of()), List.of(tower(18, 1, ARCHER)))
                .runIndependentWave(1, true);
        assertThat(r.enemiesLeaked()).isEqualTo(1);
        assertThat(events(r, SimEvent.Type.PROJECTILE_EXPIRED)).isNotEmpty();
    }

    @Test
    void projectileKeepsFlyingAfterTheTargetLeavesTheRange() {
        // fast enemy (speed 6) at the edge of the archer range: the hit lands outside the 2.5 range
        var r = new BattleSimulator(line(1000, 6, 0, 1, 1, Map.of()), List.of(tower(10, 1, ARCHER)))
                .runIndependentWave(1, true);
        assertThat(events(r, SimEvent.Type.HIT))
                .anyMatch(e -> (e.x() - 10) * (e.x() - 10) + 1 > 2.5 * 2.5 + 1e-9);
    }

    @Test
    void cannonSplashFallsOffWithDistance() {
        assertThat(Combat.splash(30, 0, 1.0, 0.4, 0.6)).isEqualTo(30.0);
        assertThat(Combat.splash(30, 0.5, 1.0, 0.4, 0.6)).isCloseTo(21.0, within(1e-12));
        assertThat(Combat.splash(30, 1.0, 1.0, 0.4, 0.6)).isCloseTo(12.0, within(1e-12));
        // enemies 0.25 apart (interval 0.25 s, speed 1): a shell on the leader also hits followers within 1.0
        var r = new BattleSimulator(line(1000, 1, 0, 3, 0.25, Map.of()), List.of(tower(10, 1, CANNON)))
                .runIndependentWave(1, true);
        long firstShellTick = events(r, SimEvent.Type.HIT).getFirst().tick();
        var firstShell = events(r, SimEvent.Type.HIT).stream().filter(e -> e.tick() == firstShellTick).toList();
        assertThat(firstShell).extracting(SimEvent::enemyId).containsExactly(0, 1, 2);
        assertThat(firstShell.get(0).value()).isEqualTo(30.0);
        assertThat(firstShell.get(1).value()).isCloseTo(30 * (1 - 0.6 * 0.25), within(1e-9));
        assertThat(firstShell.get(2).value()).isCloseTo(30 * (1 - 0.6 * 0.5), within(1e-9));
    }

    @Test
    void magicChainsToTheNearestOtherEnemyWithHalfDamage() {
        // enemies 1.0 apart: chain from the leader reaches the follower (d = 1 <= 1.5) with 9 damage
        var r = new BattleSimulator(line(1000, 1, 0.5, 2, 1.0, Map.of()), List.of(tower(10, 1, MAGIC)))
                .runIndependentWave(1, true);
        var hits = events(r, SimEvent.Type.HIT);
        long t = hits.stream().filter(e -> e.enemyId() == 1).findFirst().orElseThrow().tick();
        var sameTick = hits.stream().filter(e -> e.tick() == t).toList();
        assertThat(sameTick).extracting(SimEvent::value).containsExactly(18.0, 9.0);
        assertThat(sameTick).extracting(SimEvent::enemyId).containsExactly(0, 1);
    }

    @Test
    void iceSlowsForTwoSecondsWithoutStacking() {
        // one enemy, speed 1; ice slows to 0.6 for 40 movement ticks; two ice towers only refresh the slow
        var one = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()), List.of(tower(5, 1, ICE)))
                .runIndependentWave(1, true);
        var two = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()),
                List.of(tower(5, 1, ICE), tower(6, 1, ICE))).runIndependentWave(1, true);
        assertThat(events(one, SimEvent.Type.SLOW)).isNotEmpty().allMatch(e -> e.value() == 0.4);
        assertThat(one.usefulDamageDealt()).isZero();
        // without towers the enemy leaks at tick 399; slowed movement ticks add time
        long plain = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of())).runIndependentWave(1, false)
                .waves().getFirst().endTick();
        long slowed = one.waves().getFirst().endTick();
        assertThat(plain).isEqualTo(399);
        assertThat(slowed).isGreaterThan(plain);
        // a single slow (ice touches the route only at x = 10) costs 40 ticks x 0.4 x 0.05 = 0.8 cells = 16 ticks
        var single = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()), List.of(tower(10, 2, ICE)))
                .runIndependentWave(1, true);
        assertThat(events(single, SimEvent.Type.SLOW)).hasSize(1);
        assertThat(single.waves().getFirst().endTick()).isEqualTo(plain + 16);
        // stacking would slow below 0.6 x speed: never faster drop than one tower's slow
        assertThat(two.waves().getFirst().endTick()).isGreaterThanOrEqualTo(slowed);
    }

    /** The rules' Ice with instant damage {@code d} (SIM3c); everything else as in r1-0.1. */
    private static TowerType iceWithDamage(double d) {
        var s = ICE.stats();
        return new TowerType("ice", "Ice", ICE.price(), ICE.range(), new lv.towerdefense.domain.TowerStats(
                s.kind(), d, s.cooldown(), s.projectileSpeed(), s.splashRadius(), s.splashMinFraction(),
                s.splashFalloff(), s.chainRadius(), s.chainFactor(), s.slowFraction(), s.slowDuration()));
    }

    @Test
    void iceDamageIsInstantPhysicalAndKeepsTheSlow() {
        // SIM3c: Ice with damage 4 still slows exactly like before, and each attack also deals 4 x (1 - armor)
        TowerType ice4 = iceWithDamage(4);
        var plain = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()), List.of(tower(5, 1, ICE)))
                .runIndependentWave(1, true);
        var dmg = new BattleSimulator(line(1000, 1, 0, 1, 1, Map.of()), List.of(tower(5, 1, ice4)))
                .runIndependentWave(1, true);
        assertThat(events(dmg, SimEvent.Type.SLOW)).hasSameSizeAs(events(plain, SimEvent.Type.SLOW));
        assertThat(dmg.waves().getFirst().endTick()).isEqualTo(plain.waves().getFirst().endTick());
        assertThat(events(dmg, SimEvent.Type.HIT)).hasSameSizeAs(events(dmg, SimEvent.Type.SLOW))
                .allMatch(e -> e.value() == 4.0);
        assertThat(dmg.usefulDamageDealt()).isEqualTo(4.0 * events(dmg, SimEvent.Type.SLOW).size());
        // physical: 50 % armour halves it (unlike Magic)
        var armored = new BattleSimulator(line(1000, 1, 0.5, 1, 1, Map.of()), List.of(tower(5, 1, ice4)))
                .runIndependentWave(1, true);
        assertThat(events(armored, SimEvent.Type.HIT)).isNotEmpty().allMatch(e -> e.value() == 2.0);
        // it can kill: a 6 hp enemy dies on the second hit, leak prevented, kill credited to the Ice tower
        var kill = new BattleSimulator(line(6, 1, 0, 1, 1, Map.of()), List.of(tower(5, 1, ice4)))
                .runIndependentWave(1, false);
        assertThat(kill.enemiesKilled()).isEqualTo(1);
        assertThat(kill.usefulDamageDealt()).isEqualTo(6.0);
        assertThat(kill.towers().getFirst().kills()).isEqualTo(1);
        // damage 0 (r1-0.1 / r1-0.2) produces no HIT event at all
        assertThat(events(plain, SimEvent.Type.HIT)).isEmpty();
    }

    @Test
    void targetPriorityChoosesFirstLastStrongestWeakest() {
        RoutePath path = new RoutePath(new Route("r", straight(11)));
        var t = R1.enemyTypes().getFirst();
        var a = new EnemyState(0, 1, t, path, 50); a.distance = 6;   // leader, medium hp
        var b = new EnemyState(1, 1, t, path, 90); b.distance = 2;   // strongest, behind
        var c = new EnemyState(2, 1, t, path, 20); c.distance = 4;   // weakest
        var d = new EnemyState(3, 1, t, path, 90); d.distance = 2;   // same as b, larger id
        var all = List.of(a, b, c, d);
        assertThat(Targeting.select(all, TargetPriority.FIRST)).isSameAs(a);
        assertThat(Targeting.select(all, TargetPriority.LAST)).isSameAs(b);
        assertThat(Targeting.select(all, TargetPriority.STRONGEST)).isSameAs(b);
        assertThat(Targeting.select(all, TargetPriority.WEAKEST)).isSameAs(c);
        assertThat(Targeting.select(List.of(), TargetPriority.FIRST)).isNull();
    }

    private static List<Position> straight(int cells) {
        List<Position> p = new ArrayList<>();
        for (int x = 0; x < cells; x++) {
            p.add(new Position(x, 0));
        }
        return p;
    }

    @Test
    void scenarioTargetingOverridesTheDefault() {
        // 2 enemies 1 cell apart, equal hp: FIRST shoots the leader until it leaves the range, LAST the follower
        var first = new BattleSimulator(line(1000, 1, 0, 2, 1.0, Map.of()), List.of(tower(10, 1, ARCHER)))
                .runIndependentWave(1, true);
        var last = new BattleSimulator(line(1000, 1, 0, 2, 1.0, Map.of("archer", TargetPriority.LAST)),
                List.of(tower(10, 1, ARCHER))).runIndependentWave(1, true);
        long bothInRange = events(first, SimEvent.Type.SHOT).stream().filter(e -> e.enemyId() == 1)
                .findFirst().orElseThrow().tick();
        assertThat(events(first, SimEvent.Type.SHOT)).filteredOn(e -> e.tick() < bothInRange)
                .allMatch(e -> e.enemyId() == 0);
        assertThat(events(last, SimEvent.Type.SHOT)).anyMatch(e -> e.enemyId() == 1);
    }

    @Test
    void invalidTowerListsAreRejected() {
        Scenario s = line(10, 1, 0, 1, 1, Map.of());
        assertThatThrownBy(() -> new BattleSimulator(s, List.of(tower(3, 1, ARCHER), tower(3, 1, CANNON))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("two towers");
        TowerType noStats = new TowerType("x", "X", 10, 2.0);
        assertThatThrownBy(() -> new BattleSimulator(s, List.of(tower(3, 1, noStats))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no battle stats");
        assertThat(new BattleSimulator(s, List.of(TowerOption.EMPTY)).runIndependentWave(1, false).towers()).isEmpty();
    }
}
