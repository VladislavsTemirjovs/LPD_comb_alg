package lv.towerdefense.simulation;

import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerKind;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerStats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Deterministic fixed-step battle simulator ({@code dt = rules.tickSeconds}, 0.05 s) for a static tower layout.
 * <p>
 * Phases of every tick {@code t = tick × dt} (R1 §6, Q-R1-6):
 * <ol>
 *   <li>spawn — enemies whose spawn tick {@code waveStart + round(spawnTime / dt)} is now appear at distance 0 of
 *       their route;</li>
 *   <li>statuses — an active Ice slow gives speed {@code base × (1 − fraction)} for this tick and counts down one
 *       tick; it ends after {@code round(slowDuration / dt)} slowed movement ticks;</li>
 *   <li>movement — {@code distance += speed × dt} for every live enemy, including the ones spawned this tick;</li>
 *   <li>leak — enemies with {@code distance ≥ length} (1e-9 tolerance) damage the base and are removed, in id order.
 *       A full battle stops at the first leak that brings the base to ≤ 0 HP;</li>
 *   <li>projectiles — in creation order. A projectile whose target is gone (dead or leaked) disappears without
 *       effect. Otherwise it moves {@code projectileSpeed × dt} towards the target's current position; if it is
 *       within that step it hits (it keeps flying if the target has left the tower's range). Archer: damage to the
 *       target. Cannon: every live enemy within {@code splashRadius} of the impact point (target position, d = 0
 *       for the target) takes {@code D × max(minFraction, 1 − falloff × d / R)};</li>
 *   <li>towers — in option-id order; the cooldown counts down one tick, at 0 a tower with a live enemy in range
 *       ({@code dx² + dy² ≤ r² + 1e-9}) picks one by its target priority ({@link Targeting}) and fires, cooldown
 *       {@code round(cooldown / dt)} ticks. Archer/Cannon launch a homing projectile from the tower centre. Magic hits
 *       instantly (ignores armor) and chains to the nearest other live enemy within {@code chainRadius} of the
 *       primary target with {@code chainFactor × D} (tie: FIRST, then id). Ice applies its slow: a stronger slow
 *       replaces the active one, an equal one restarts its duration, a weaker one is ignored;</li>
 *   <li>telemetry — events, only when requested.</li>
 * </ol>
 * Physical damage is reduced by armor ({@code raw × (1 − armor)}); hit points are doubles without rounding, an enemy
 * dies at {@code hp ≤ 1e-9} and is removed at once. Useful damage = {@code min(applied, hp before the hit)}.
 * <p>
 * Wave lifecycle: a wave ends in the tick {@code e} in which no enemy is left to spawn, none is alive and no
 * projectile is in flight. In a full battle the next wave's first tick is {@code e + 1 + round(pauseBetweenWaves /
 * dt)}; tower cooldowns carry over. Enemy ids are the spawn order within the run. All iteration orders are fixed,
 * so runs are reproducible bit for bit.
 */
public final class BattleSimulator {

    /** Simulator rules version (R1 phases + SIM1/SIM2 decisions); part of replay provenance and cache signatures. */
    public static final String VERSION = "sim-1.0";
    /**
     * Representative independent waves W (EVALUATION_MODEL §2; S4 = wave 25, S5 = wave 50). Other waves can be
     * evaluated as well.
     */
    public static final List<Integer> REPRESENTATIVE_WAVES = List.of(10, 25, 35, 50);

    private static final double EPS = Combat.EPS;
    /** Safety net against a wave that never ends (cannot happen with validated rules). */
    private static final long MAX_TICKS_PER_WAVE = 10_000_000L;

    private final Scenario scenario;
    private final GameRules rules;
    private final double dt;
    private final Map<String, RoutePath> paths = new LinkedHashMap<>();
    private final List<TowerOption> towers;

    /** Simulator without towers. */
    public BattleSimulator(Scenario scenario) {
        this(scenario, List.of());
    }

    /**
     * @param towers built towers (EMPTY options are ignored); simulated in option-id order
     * @throws IllegalArgumentException if the scenario has no rules, a tower type has no battle stats, or two towers
     *                                  share a cell
     */
    public BattleSimulator(Scenario scenario, List<TowerOption> towers) {
        if (scenario.rules() == null) {
            throw new IllegalArgumentException("scenario '" + scenario.id() + "' has no rules catalog");
        }
        this.scenario = scenario;
        this.rules = scenario.rules();
        this.dt = rules.tickSeconds();
        for (Route r : scenario.map().routes()) {
            paths.put(r.id(), new RoutePath(r));
        }
        List<TowerOption> built = new ArrayList<>(towers.stream().filter(o -> o != null && !o.isEmpty()).toList());
        built.sort(Comparator.comparing(TowerOption::getId));
        Set<String> cells = new HashSet<>();
        for (TowerOption o : built) {
            if (o.getType().stats() == null) {
                throw new IllegalArgumentException("tower type '" + o.getType().id() + "' has no battle stats");
            }
            if (!cells.add(o.getCell().id())) {
                throw new IllegalArgumentException("two towers on cell " + o.getCell().id());
            }
        }
        this.towers = List.copyOf(built);
    }

    public Scenario scenario() {
        return scenario;
    }

    /** Built towers in simulation order (option id), EMPTY options removed. */
    public List<TowerOption> towers() {
        return towers;
    }

    /** Target priority of a tower type: scenario override, else the rules' default, else FIRST. */
    public TargetPriority targetPriority(String towerTypeId) {
        return priorityOf(towerTypeId);
    }

    /**
     * Independent wave {@code wave} without events, as metrics for E_w.
     *
     * @throws IllegalArgumentException if the wave is outside 1..rules.waves
     */
    public WaveMetrics evaluateWave(int wave) {
        WavePlan plan = plan(wave);
        BattleResult r = new Run(BattleResult.Mode.INDEPENDENT_WAVE, false).execute(List.of(plan));
        WaveResult w = r.waves().getFirst();
        double totalHp = plan.spawns().stream().mapToDouble(SpawnPlan::maxHp).sum();
        return new WaveMetrics(wave, w.spawned(), totalHp, plan.potentialLeakDamage(), w.baseDamage(), w.leaked(),
                w.killed(), r.usefulDamageDealt(), w.endTick() - w.startTick() + 1);
    }

    /** {@link #evaluateWave} for each wave, in the given order. */
    public List<WaveMetrics> evaluateWaves(List<Integer> waves) {
        return waves.stream().map(this::evaluateWave).toList();
    }

    public WavePlan plan(int wave) {
        if (wave < 1 || wave > rules.waves().waves()) {
            throw new IllegalArgumentException("wave " + wave + " is outside 1.." + rules.waves().waves());
        }
        return WaveGenerator.generate(rules, scenario.map().routes(), scenario.routeAssignment(), wave);
    }

    /** One wave from a fresh state (full base HP, cooldowns 0); runs to the end even if the base HP drops below 0. */
    public BattleResult runIndependentWave(int wave, boolean recordEvents) {
        return new Run(BattleResult.Mode.INDEPENDENT_WAVE, recordEvents).execute(List.of(plan(wave)));
    }

    /** Waves 1..N in order with persistent base HP; stops as soon as the base HP reaches 0. */
    public BattleResult runFullBattle(boolean recordEvents) {
        List<WavePlan> plans = new ArrayList<>();
        for (int n = 1; n <= rules.waves().waves(); n++) {
            plans.add(plan(n));
        }
        return new Run(BattleResult.Mode.FULL_BATTLE, recordEvents).execute(plans);
    }

    private TargetPriority priorityOf(String towerTypeId) {
        TargetPriority p = scenario.targeting() == null ? null : scenario.targeting().get(towerTypeId);
        if (p == null && rules.defaultTargeting() != null) {
            p = rules.defaultTargeting().get(towerTypeId);
        }
        return p == null ? TargetPriority.FIRST : p;
    }

    private final class Tower {
        final TowerOption option;
        final TowerStats stats;
        final double x;
        final double y;
        final double range;
        final TargetPriority priority;
        final int cooldownTicks;
        int cooldown;
        int shots;
        int hits;
        int kills;
        double useful;
        int prevented;
        int slows;

        Tower(TowerOption option) {
            this.option = option;
            this.stats = option.getType().stats();
            this.x = option.getCell().x();
            this.y = option.getCell().y();
            this.range = option.getType().range();
            this.priority = priorityOf(option.getType().id());
            this.cooldownTicks = Math.max(1, (int) Math.round(stats.cooldown() / dt));
        }
    }

    private static final class Projectile {
        final Tower tower;
        final EnemyState target;
        double x;
        double y;

        Projectile(Tower tower, EnemyState target) {
            this.tower = tower;
            this.target = target;
            this.x = tower.x;
            this.y = tower.y;
        }
    }

    /** State of one run (independent wave or full battle). */
    private final class Run {
        final BattleResult.Mode mode;
        final boolean recordEvents;
        final List<SimEvent> events = new ArrayList<>();
        final List<Tower> towerStates = new ArrayList<>();
        final List<EnemyState> alive = new ArrayList<>();
        final List<Projectile> projectiles = new ArrayList<>();
        long tick;
        int currentWave;
        int baseDamage;
        int waveKilled;
        int killedTotal;
        double usefulTotal;
        int preventedTotal;

        Run(BattleResult.Mode mode, boolean recordEvents) {
            this.mode = mode;
            this.recordEvents = recordEvents;
            towers.forEach(o -> towerStates.add(new Tower(o)));
        }

        BattleResult execute(List<WavePlan> plans) {
            boolean stopOnDeath = mode == BattleResult.Mode.FULL_BATTLE;
            long pauseTicks = Math.round(rules.waves().pauseBetweenWaves() / dt);
            List<WaveResult> waveResults = new ArrayList<>();
            int spawnedTotal = 0;
            int leakedTotal = 0;
            int nextId = 0;
            boolean destroyed = false;

            for (int w = 0; w < plans.size() && !destroyed; w++) {
                WavePlan plan = plans.get(w);
                currentWave = plan.number();
                long start = tick;
                long[] spawnTick = new long[plan.spawns().size()];
                for (int i = 0; i < spawnTick.length; i++) {
                    spawnTick[i] = start + Math.round(plan.spawns().get(i).spawnTime() / dt);
                }
                emit(SimEvent.Type.WAVE_START, null, null, Double.NaN, Double.NaN, 0);
                int next = 0;
                int waveLeaked = 0;
                int waveDamage = 0;
                waveKilled = 0;
                while (next < spawnTick.length || !alive.isEmpty() || !projectiles.isEmpty()) {
                    if (tick - start > MAX_TICKS_PER_WAVE) {
                        throw new IllegalStateException("wave " + plan.number() + " did not end");
                    }
                    // 1. spawn
                    while (next < spawnTick.length && spawnTick[next] == tick) {
                        SpawnPlan s = plan.spawns().get(next++);
                        EnemyState e = new EnemyState(nextId++, plan.number(), s.type(), paths.get(s.routeId()),
                                s.maxHp());
                        alive.add(e);
                        spawnedTotal++;
                        emit(SimEvent.Type.SPAWN, e, null, e.x, e.y, e.hp);
                    }
                    // 2. statuses + 3. movement
                    for (EnemyState e : alive) {
                        double speed = e.type.speed();
                        if (e.slowTicks > 0) {
                            speed *= 1.0 - e.slowFraction;
                            if (--e.slowTicks == 0) {
                                e.slowFraction = 0;
                            }
                        }
                        e.distance += speed * dt;
                        e.updatePosition();
                    }
                    // 4. leak (alive is in id order)
                    for (int i = 0; i < alive.size(); ) {
                        EnemyState e = alive.get(i);
                        if (e.distance < e.path.length() - EPS) {
                            i++;
                            continue;
                        }
                        alive.remove(i);
                        e.alive = false;
                        int damage = e.type.leakDamage();
                        baseDamage += damage;
                        waveDamage += damage;
                        waveLeaked++;
                        leakedTotal++;
                        int hpNow = rules.baseHp() - baseDamage;
                        double[] basePos = e.path.positionAt(e.path.length());
                        emit(SimEvent.Type.LEAK, e, null, basePos[0], basePos[1], hpNow);
                        if (stopOnDeath && hpNow <= 0) {
                            destroyed = true;
                            emit(SimEvent.Type.BASE_DESTROYED, null, null, Double.NaN, Double.NaN, hpNow);
                            break;
                        }
                    }
                    if (destroyed) {
                        break;
                    }
                    // 5. projectiles
                    moveProjectiles();
                    // 6. towers
                    for (Tower t : towerStates) {
                        fireIfReady(t);
                    }
                    tick++;
                }
                long end = destroyed ? tick : tick - 1;
                waveResults.add(new WaveResult(plan.number(), next, waveLeaked, waveKilled, waveDamage, start, end,
                        !destroyed));
                if (!destroyed) {
                    emitAt(end, SimEvent.Type.WAVE_END, null, null, Double.NaN, Double.NaN,
                            rules.baseHp() - baseDamage);
                    tick = end + 1 + pauseTicks;
                }
            }
            int remaining = rules.baseHp() - baseDamage;
            if (stopOnDeath) {
                remaining = Math.max(0, remaining);
            }
            int completed = (int) waveResults.stream().filter(WaveResult::completed).count();
            long lastTick = waveResults.isEmpty() ? 0 : waveResults.getLast().endTick();
            List<TowerStatsResult> stats = towerStates.stream().map(t -> new TowerStatsResult(t.option.getId(),
                    t.option.getType().id(), t.shots, t.hits, t.kills, t.useful, t.prevented, t.slows)).toList();
            return new BattleResult(mode, completed, rules.baseHp(), remaining, baseDamage, spawnedTotal,
                    leakedTotal, killedTotal, usefulTotal, preventedTotal, rules.baseHp() - baseDamage > 0,
                    lastTick + 1, List.copyOf(waveResults), stats, List.copyOf(events));
        }

        void moveProjectiles() {
            for (int i = 0; i < projectiles.size(); ) {
                Projectile p = projectiles.get(i);
                if (!p.target.alive) {
                    projectiles.remove(i);
                    emit(SimEvent.Type.PROJECTILE_EXPIRED, p.target, p.tower, p.x, p.y, 0);
                    continue;
                }
                double dx = p.target.x - p.x;
                double dy = p.target.y - p.y;
                double dist = Math.hypot(dx, dy);
                double step = p.tower.stats.projectileSpeed() * dt;
                if (dist <= step + EPS) {
                    projectiles.remove(i);
                    p.tower.hits++;
                    impact(p.tower, p.target);
                    continue;
                }
                p.x += dx / dist * step;
                p.y += dy / dist * step;
                i++;
            }
        }

        void impact(Tower t, EnemyState target) {
            TowerStats s = t.stats;
            if (s.kind() == TowerKind.CANNON) {
                double ix = target.x;
                double iy = target.y;
                for (EnemyState e : List.copyOf(alive)) {
                    double d = Math.hypot(e.x - ix, e.y - iy);
                    if (d <= s.splashRadius() + EPS) {
                        double raw = Combat.splash(s.damage(), d, s.splashRadius(), s.splashMinFraction(),
                                s.splashFalloff());
                        damage(t, e, Combat.afterArmor(raw, e.type.physicalArmor()));
                    }
                }
            } else {
                damage(t, target, Combat.afterArmor(s.damage(), target.type.physicalArmor()));
            }
        }

        void fireIfReady(Tower t) {
            if (t.cooldown > 0) {
                t.cooldown--;
            }
            if (t.cooldown > 0) {
                return;
            }
            List<EnemyState> inRange = new ArrayList<>();
            for (EnemyState e : alive) {
                if (Combat.inRange(t.x, t.y, t.range, e.x, e.y)) {
                    inRange.add(e);
                }
            }
            EnemyState target = Targeting.select(inRange, t.priority);
            if (target == null) {
                return;
            }
            t.cooldown = t.cooldownTicks;
            t.shots++;
            emit(SimEvent.Type.SHOT, target, t, target.x, target.y, 0);
            TowerStats s = t.stats;
            switch (s.kind()) {
                case ARCHER, CANNON -> projectiles.add(new Projectile(t, target));
                case MAGIC -> {
                    t.hits++;
                    double px = target.x;
                    double py = target.y;
                    damage(t, target, s.damage());
                    EnemyState chained = null;
                    double best = Double.POSITIVE_INFINITY;
                    for (EnemyState e : alive) {
                        if (e == target) {
                            continue;
                        }
                        double d = Math.hypot(e.x - px, e.y - py);
                        if (d <= s.chainRadius() + EPS && (d < best - EPS
                                || (Math.abs(d - best) <= EPS && Targeting.order(TargetPriority.FIRST)
                                .compare(e, chained) < 0))) {
                            best = d;
                            chained = e;
                        }
                    }
                    if (chained != null) {
                        damage(t, chained, s.damage() * s.chainFactor());
                    }
                }
                case ICE -> {
                    t.hits++;
                    applySlow(t, target, s.slowFraction(), (int) Math.round(s.slowDuration() / dt));
                    // SIM3c: optional instant physical damage after the slow (0 in r1-0.1 / r1-0.2: no HIT event)
                    damage(t, target, Combat.afterArmor(s.damage(), target.type.physicalArmor()));
                }
            }
        }

        void applySlow(Tower t, EnemyState e, double fraction, int ticks) {
            if (fraction < e.slowFraction - EPS && e.slowTicks > 0) {
                return;   // weaker than the active slow: ignored
            }
            e.slowFraction = Math.max(fraction, e.slowTicks > 0 ? e.slowFraction : 0);
            e.slowTicks = ticks;
            t.slows++;
            emit(SimEvent.Type.SLOW, e, t, e.x, e.y, fraction);
        }

        void damage(Tower t, EnemyState e, double applied) {
            if (!e.alive || applied <= 0) {
                return;
            }
            double useful = Math.min(applied, e.hp);
            e.hp -= applied;
            t.useful += useful;
            usefulTotal += useful;
            emit(SimEvent.Type.HIT, e, t, e.x, e.y, useful);
            if (e.hp <= EPS) {
                e.alive = false;
                alive.remove(e);
                t.kills++;
                t.prevented += e.type.leakDamage();
                killedTotal++;
                waveKilled++;
                preventedTotal += e.type.leakDamage();
                emit(SimEvent.Type.DEATH, e, t, e.x, e.y, 0);
            }
        }

        void emit(SimEvent.Type type, EnemyState e, Tower t, double x, double y, double value) {
            emitAt(tick, type, e, t, x, y, value);
        }

        void emitAt(long at, SimEvent.Type type, EnemyState e, Tower t, double x, double y, double value) {
            if (!recordEvents) {
                return;
            }
            events.add(new SimEvent(at, at * dt, type, currentWave, e == null ? -1 : e.id,
                    e == null ? null : e.type.id(), e == null ? null : e.path.id(),
                    t == null ? null : t.option.getId(), x, y, value));
        }
    }
}
