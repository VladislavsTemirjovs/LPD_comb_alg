package lv.towerdefense.bench;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.DefensePlanFactory;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * D4 — reference search directly on the battle outcome (no score model): first-improvement hill climbing with
 * random restarts, every candidate layout played in the full 50-wave battle. Fitness = waves completed · 10⁷ + useful
 * damage dealt (progress inside the fatal wave breaks ties). Moves: replace one tower by any option, or add one
 * option; only hard-feasible layouts (distinct cells, ≤ maxTowers, ≤ budget). It is a heuristic: its result is a
 * lower bound of the battle optimum, used to measure how far the score optimum is from the best known battle
 * layout. Far too slow for the solver loop (one evaluation = one full battle), which is why the score exists.
 */
public final class BattleOracle {

    public record Result(int waves, int baseHp, List<TowerOption> layout, long evaluations, long millis) {
    }

    private final Scenario sc;
    private final List<TowerOption> options;
    private long evaluations;

    private BattleOracle(Scenario sc) {
        this.sc = sc;
        this.options = DefensePlanFactory.fromScenario(sc).getTowerOptions().stream().filter(o -> !o.isEmpty())
                .toList();
    }

    private double fitness(List<TowerOption> l) {
        evaluations++;
        BattleResult r = new BattleSimulator(sc, l).runFullBattle(false);
        return r.wavesCompleted() * 1e7 + r.usefulDamageDealt();
    }

    private boolean feasible(List<TowerOption> l) {
        Set<String> cells = new HashSet<>();
        int price = 0;
        for (TowerOption o : l) {
            if (!cells.add(o.getCell().id())) {
                return false;
            }
            price += o.getPrice();
        }
        return l.size() <= sc.maxTowers() && price <= sc.budget();
    }

    /** {@code restarts} climbs from random feasible layouts (seeded), plus one from each of {@code starts}. */
    public static Result search(Scenario sc, int restarts, long seed, List<List<TowerOption>> starts) {
        long t0 = System.nanoTime();
        BattleOracle o = new BattleOracle(sc);
        SplittableRandom rnd = new SplittableRandom(seed);
        List<List<TowerOption>> initial = new ArrayList<>(starts);
        for (int r = 0; r < restarts; r++) {
            List<TowerOption> cur = new ArrayList<>();
            for (int tries = 0; tries < 1000 && cur.size() < sc.maxTowers(); tries++) {
                List<TowerOption> n = new ArrayList<>(cur);
                n.add(o.options.get(rnd.nextInt(o.options.size())));
                if (o.feasible(n)) {
                    cur = n;
                }
                if (rnd.nextInt(20) == 0) {
                    break;
                }
            }
            initial.add(cur);
        }
        double best = -1;
        List<TowerOption> bestLayout = List.of();
        for (List<TowerOption> start : initial) {
            List<TowerOption> cur = new ArrayList<>(start);
            double f = o.fitness(cur);
            boolean improved = true;
            while (improved) {
                improved = false;
                for (int i = 0; i <= cur.size() && !improved; i++) {
                    for (TowerOption opt : o.options) {
                        List<TowerOption> n = new ArrayList<>(cur);
                        if (i < cur.size()) {
                            n.set(i, opt);
                        } else {
                            n.add(opt);
                        }
                        if (!o.feasible(n)) {
                            continue;
                        }
                        double g = o.fitness(n);
                        if (g > f) {
                            f = g;
                            cur = n;
                            improved = true;
                            break;
                        }
                    }
                }
            }
            if (f > best) {
                best = f;
                bestLayout = cur;
            }
        }
        List<TowerOption> sorted = bestLayout.stream().sorted(Comparator.comparing(TowerOption::getId)).toList();
        BattleResult b = new BattleSimulator(sc, sorted).runFullBattle(false);
        return new Result(b.wavesCompleted(), b.baseHpRemaining(), sorted, o.evaluations,
                (System.nanoTime() - t0) / 1_000_000);
    }

    /** Arguments: {@code [--restarts 12] [--seed 42] files...}; one CSV row per instance. */
    public static void main(String[] args) throws Exception {
        int restarts = 12;
        long seed = 42;
        List<String> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--restarts" -> restarts = Integer.parseInt(args[++i]);
                case "--seed" -> seed = Long.parseLong(args[++i]);
                default -> files.add(args[i]);
            }
        }
        System.out.println("instance,restarts,seed,evaluations,ms,waves,baseHp,towers,price,budget,layout");
        for (String f : files) {
            Scenario sc = InstanceProfiler.load(Path.of(f));
            Result r = search(sc, restarts, seed, List.of());
            System.out.printf(Locale.ROOT, "%s,%d,%d,%d,%d,%d,%d,%d,%d,%d,%s%n", sc.id(), restarts, seed,
                    r.evaluations(), r.millis(), r.waves(), r.baseHp(), r.layout().size(),
                    r.layout().stream().mapToInt(TowerOption::getPrice).sum(), sc.budget(),
                    String.join(" ", r.layout().stream().map(TowerOption::getId).toList()));
        }
    }
}
