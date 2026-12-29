package lv.towerdefense.bench;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.ScoreBounds;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.DefensePlanFactory;

import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Collectors;

/**
 * D6 — data for calibrating the weights w1…w8 from the battle outcome. For every instance it collects hard-feasible
 * layouts from three sources and stores, per layout, the eight normalised criterion values
 * {@code f_c = raw_c / U_c} (the same fixed bounds {@code U_c} the score uses, normalisation N1) next to the
 * independent 50-wave battle result. Because the soft score is {@code Σ_c (w_c/Σw)·f_c} (up to one rounding per
 * match), weights that order these layouts like the battle does are exactly the weights the solver needs.
 * <ul>
 *   <li>{@code random}: seeded random feasible layouts ({@link InitialSolutions#random}) — the broad picture;</li>
 *   <li>{@code solver}: the final layout of a short solver run per weight vector of {@link WeightCandidates}
 *       (profiles, single criteria, random simplex points; Tabu Search and Simulated Annealing alternate) — the
 *       region the optimiser actually ends in;</li>
 *   <li>{@code neighbor}: small feasible changes of each solver layout (change a tower's type, move it to another
 *       cell, remove it, add one) — contrasts among near-optimal layouts, which decide the solver's choice.</li>
 * </ul>
 * Arguments: {@code --out f.csv [--random 300] [--solver 40] [--neighbors 5] [--seed 6]
 * [--moves xs=20000,s=100000,m=200000,l=300000,xl=300000] [--threads 1] files...}. Everything is reproducible from
 * the seed (move-limited runs); rows are written per task, so their order may differ between parallel runs.
 */
public final class LayoutSampler {

    public static final String VERSION = "d6-sampler-1";

    public static final String HEADER = "instance,class,seed,split,source,sourceId,towers,price,budget,"
            + "f1,f2,f3,f4,f5,f6,f7,f8,waves,baseHp,usefulDamage,killed,leaked,layout";

    /** The eight model criteria in feature order f1…f8. */
    public static final List<Criterion> CRITERIA = List.of(Criterion.S1_COVERAGE, Criterion.S2_WEAKEST_ROUTE,
            Criterion.S3_ANGLE, Criterion.S4_WAVE_25, Criterion.S5_WAVE_50, Criterion.S6_UNIQUE_COVERAGE,
            Criterion.S7_SAVINGS, Criterion.S8_SYNERGY);

    private LayoutSampler() {
    }

    /** A plan of {@code sc} in which every criterion is computed (equal weights S1–S8, bounds attached). */
    public static DefensePlan plan(Scenario sc) {
        return DefensePlanFactory.fromScenario(sc, EvaluationWeights.preset("PROFILE_S1_S8"));
    }

    /** The last plan built on this thread (tasks of one instance follow each other, so loading is rare). */
    private static final ThreadLocal<DefensePlan> PLAN = new ThreadLocal<>();

    private static DefensePlan threadPlan(Scenario sc) {
        DefensePlan p = PLAN.get();
        if (p == null || !p.getScenarioId().equals(sc.id())) {
            p = plan(sc);
            PLAN.set(p);
        }
        return p;
    }

    /** Puts {@code layout} into the plan's slots (the rest EMPTY). */
    public static void setLayout(DefensePlan plan, List<TowerOption> layout) {
        if (layout.size() > plan.getPlacements().size()) {
            throw new IllegalArgumentException("more towers than slots");
        }
        TowerOption empty = plan.getTowerOptions().stream().filter(TowerOption::isEmpty).findFirst().orElseThrow();
        List<TowerPlacement> slots = plan.getPlacements();
        for (int i = 0; i < slots.size(); i++) {
            slots.get(i).setOption(i < layout.size() ? layout.get(i) : empty);
        }
    }

    /** Normalised criterion values {@code raw_c / U_c} of the plan's current layout, in {@link #CRITERIA} order. */
    public static double[] features(DefensePlan plan) {
        ScoreBounds b = plan.getWeights().bounds();
        double[] f = new double[CRITERIA.size()];
        for (int i = 0; i < f.length; i++) {
            Criterion c = CRITERIA.get(i);
            long u = b.of(c);
            f[i] = u == 0 ? 0.0 : (double) plan.criterionRaw(c) / u;
        }
        return f;
    }

    /** Hard feasibility of a layout: distinct cells, at most maxTowers, total price within the budget. */
    public static boolean feasible(Scenario sc, List<TowerOption> l) {
        Set<String> cells = new HashSet<>();
        int price = 0;
        for (TowerOption o : l) {
            if (o.isEmpty() || !cells.add(o.getCell().id())) {
                return false;
            }
            price += o.getPrice();
        }
        return l.size() <= sc.maxTowers() && price <= sc.budget();
    }

    /**
     * A random feasible neighbour of {@code base} that differs from it: change one tower's type (same cell), move one
     * tower to another cell (same type), remove one tower, or add one option; {@code null} after 200 failed tries.
     */
    public static List<TowerOption> neighbor(Scenario sc, List<TowerOption> options, List<TowerOption> base,
                                             SplittableRandom rnd) {
        Map<String, List<TowerOption>> byCell = options.stream().collect(Collectors.groupingBy(
                o -> o.getCell().id(), LinkedHashMap::new, Collectors.toList()));
        Map<String, List<TowerOption>> byType = options.stream().collect(Collectors.groupingBy(
                o -> o.getType().id(), LinkedHashMap::new, Collectors.toList()));
        for (int tries = 0; tries < 200; tries++) {
            List<TowerOption> n = new ArrayList<>(base);
            int kind = rnd.nextInt(4);
            if (kind < 3 && n.isEmpty()) {
                kind = 3;
            }
            switch (kind) {
                case 0 -> {   // change type
                    int i = rnd.nextInt(n.size());
                    List<TowerOption> same = byCell.get(n.get(i).getCell().id());
                    n.set(i, same.get(rnd.nextInt(same.size())));
                }
                case 1 -> {   // move to another cell
                    int i = rnd.nextInt(n.size());
                    List<TowerOption> same = byType.get(n.get(i).getType().id());
                    n.set(i, same.get(rnd.nextInt(same.size())));
                }
                case 2 -> n.remove(rnd.nextInt(n.size()));
                default -> n.add(options.get(rnd.nextInt(options.size())));
            }
            if (feasible(sc, n) && !key(n).equals(key(base))) {
                return n;
            }
        }
        return null;
    }

    /** Order-independent identity of a layout. */
    public static String key(List<TowerOption> l) {
        return l.stream().map(TowerOption::getId).sorted().collect(Collectors.joining(";"));
    }

    private static String row(Scenario sc, String clazz, int seed, String source, String sourceId, DefensePlan plan,
                              List<TowerOption> layout) {
        setLayout(plan, layout);
        double[] f = features(plan);
        BattleResult b = new BattleSimulator(sc, layout).runFullBattle(false);
        StringBuilder s = new StringBuilder();
        s.append(String.join(",", sc.id(), clazz, Integer.toString(seed),
                clazz.equals("other") ? "other" : ScenarioGenerator.split(seed), source,
                sourceId, Integer.toString(layout.size()),
                Integer.toString(layout.stream().mapToInt(TowerOption::getPrice).sum()),
                Integer.toString(sc.budget())));
        for (double v : f) {
            s.append(',').append(String.format(Locale.ROOT, "%.6f", v));
        }
        s.append(String.format(Locale.ROOT, ",%d,%d,%.1f,%d,%d,%s", b.wavesCompleted(), b.baseHpRemaining(),
                b.usefulDamageDealt(), b.enemiesKilled(), b.enemiesLeaked(), key(layout)));
        return s.toString();
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = new LinkedHashMap<>();
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                opt.put(args[i].substring(2), args[++i]);
            } else {
                files.add(Path.of(args[i]));
            }
        }
        Path out = Path.of(opt.getOrDefault("out", "layouts.csv"));
        int nRandom = Integer.parseInt(opt.getOrDefault("random", "300"));
        int nSolver = Integer.parseInt(opt.getOrDefault("solver", "40"));
        int nNeighbors = Integer.parseInt(opt.getOrDefault("neighbors", "5"));
        long seed = Long.parseLong(opt.getOrDefault("seed", "6"));
        int threads = Integer.parseInt(opt.getOrDefault("threads", "1"));
        Map<String, Long> moves = new LinkedHashMap<>();
        for (String kv : opt.getOrDefault("moves", "xs=20000,s=100000,m=200000,l=300000,xl=300000").split(",")) {
            String[] p = kv.split("=");
            moves.put(p[0], Long.parseLong(p[1]));
        }
        List<String> weightSpecs = solverWeights(nSolver, seed);
        if (out.toAbsolutePath().getParent() != null) {
            Files.createDirectories(out.toAbsolutePath().getParent());
        }
        List<Runnable> tasks = new ArrayList<>();
        long wallStart = System.currentTimeMillis();
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            w.println(HEADER);
            for (Path file : files) {
                Scenario sc = InstanceProfiler.load(file);
                String[] parts = sc.id().split("-");   // d1-<class>-s<seed>
                boolean generated = parts.length >= 3 && parts[2].matches("s\\d+");
                String clazz = generated ? parts[1] : "other";
                int instSeed = generated ? Integer.parseInt(parts[2].substring(1)) : 0;
                long limit = moves.getOrDefault(clazz, moves.values().iterator().next());
                tasks.add(() -> {   // random layouts
                    DefensePlan plan = threadPlan(sc);
                    List<String> rows = new ArrayList<>();
                    for (int i = 0; i < nRandom; i++) {
                        InitialSolutions.random(plan, seed * 1_000_003L + i);
                        List<TowerOption> l = plan.getPlacements().stream().filter(TowerPlacement::isActive)
                                .map(TowerPlacement::getOption).toList();
                        rows.add(row(sc, clazz, instSeed, "random", "r" + i, plan, l));
                    }
                    synchronized (w) {
                        rows.forEach(w::println);
                        w.flush();
                    }
                    System.out.printf("%s: %d random layouts%n", sc.id(), nRandom);
                });
                for (int j = 0; j < weightSpecs.size(); j++) {
                    String spec = weightSpecs.get(j);
                    String alg = j % 2 == 0 ? "TABU_SEARCH" : "SIMULATED_ANNEALING";
                    long runSeed = seed + j;
                    tasks.add(() -> {   // one solver run + its neighbours
                        BenchmarkRunner.Outcome o = BenchmarkRunner.run(sc, new BenchmarkRunner.Run("d6", spec,
                                BenchmarkRunner.weights(spec), "moves", limit, alg, "CH", runSeed));
                        DefensePlan plan = threadPlan(sc);
                        List<TowerOption> options = plan.getTowerOptions().stream().filter(t -> !t.isEmpty())
                                .toList();
                        String id = (alg.equals("TABU_SEARCH") ? "TS" : "SA") + ":" + spec.replace(',', ';');
                        List<String> rows = new ArrayList<>();
                        rows.add(row(sc, clazz, instSeed, "solver", id, plan, o.layout()));
                        SplittableRandom rnd = new SplittableRandom(runSeed * 7919L + instSeed);
                        for (int k = 0; k < nNeighbors; k++) {
                            List<TowerOption> n = neighbor(sc, options, o.layout(), rnd);
                            if (n != null) {
                                rows.add(row(sc, clazz, instSeed, "neighbor", id + "/n" + k, plan, n));
                            }
                        }
                        synchronized (w) {
                            rows.forEach(w::println);
                            w.flush();
                        }
                        System.out.printf("%s: %s %s → %d waves%n", sc.id(), alg, spec,
                                o.battle().wavesCompleted());
                    });
                }
            }
            if (threads <= 1) {
                tasks.forEach(Runnable::run);
            } else {
                ExecutorService pool = Executors.newFixedThreadPool(threads);
                try {
                    List<Future<?>> fs = tasks.stream().<Future<?>>map(pool::submit).toList();
                    for (Future<?> f : fs) {
                        f.get();
                    }
                } finally {
                    pool.shutdown();
                }
            }
        }
        RunManifest.write(Path.of(out + ".env.json"), args, threads, tasks.size(), wallStart,
                System.currentTimeMillis());
    }

    /** The weight vectors of the {@code n} solver runs: the first {@code n} candidates of {@link WeightCandidates}. */
    static List<String> solverWeights(int n, long seed) {
        return WeightCandidates.generate(Math.max(0, n - 12), seed, 20).subList(0, n);
    }
}
