package lv.towerdefense.bench;

import ai.timefold.solver.core.api.solver.Solver;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.constructionheuristic.ConstructionHeuristicPhaseConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import ai.timefold.solver.core.impl.solver.DefaultSolver;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.Algorithm;
import lv.towerdefense.solver.DefensePlanFactory;
import lv.towerdefense.solver.Neighborhood;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * D2/D3 — benchmark harness. One run = (instance, weights, algorithm, initial solution, seed, control); each run
 * builds the plan from the cached evaluation tables (precompute is measured separately by {@link InstanceProfiler}),
 * solves single-threaded, then plays the final layout in the independent 50-wave battle. One CSV row per run.
 * <ul>
 *   <li>{@code algorithm}: LATE_ACCEPTANCE, HILL_CLIMBING, TABU_SEARCH, SIMULATED_ANNEALING, CH_ONLY (construction
 *       heuristic alone, a baseline) or INIT_ONLY (the GREEDY / RANDOM layout without search, a baseline).</li>
 *   <li>{@code init}: CH (Timefold FIRST_FIT phase), GREEDY or RANDOM ({@link InitialSolutions}; then only the local
 *       search phase runs).</li>
 *   <li>{@code control}: {@code time} = spent-limit seconds (no unimproved limit, so every run gets the same time);
 *       {@code moves} = Timefold move count limit (evaluated moves of all phases; CPU-independent and reproducible).</li>
 * </ul>
 * Arguments: {@code --out f.csv --control time|moves --limit xs=5,s=10,... --algorithms LA,HC,TS,SA,CH_ONLY
 * --inits CH,GREEDY,RANDOM --seeds 0,1,2,3,4 --weights PROFILE_S1_S8 --tag name files...}. A weight vector may be
 * given inline as {@code S1=3,S2=1,...} with {@code --weights}; several vectors are separated by {@code |} or listed one
 * per line in {@code --weights-file} (D3 candidates). {@code --threads n} runs move-limited runs in parallel (refused
 * for wall-time control). Rows are appended, so runs can be resumed. {@code --neighborhoods FULL,NO_SYNERGY,NEARBY,
 * CHANGE_ONLY} (P1-N1/N2) repeats every run per local search move set; a run with a set other than FULL is tagged
 * {@code <tag>/<set>}.
 */
public final class BenchmarkRunner {

    public static final String HEADER = "tag,instance,class,split,weights,control,limit,algorithm,init,seed,initHard,"
            + "initSoft,hard,soft,feasible,timeMs,timeToBestMs,moves,movesPerSec,towers,price,budget,waves,baseHp,"
            + "killed,leaked,layout,prepareMs,chSteps,lsSteps,lsBestStep,scoreCalcs";

    private BenchmarkRunner() {
    }

    /** One configuration; {@code neighborhood} is the local search move set (P1-N1/N2, default FULL). */
    public record Run(String tag, String weightsName, EvaluationWeights weights, String control, long limit,
                      String algorithm, String init, long seed, Neighborhood neighborhood) {
        public Run(String tag, String weightsName, EvaluationWeights weights, String control, long limit,
                   String algorithm, String init, long seed) {
            this(tag, weightsName, weights, control, limit, algorithm, init, seed, Neighborhood.FULL);
        }
    }

    /**
     * One run's result. Effort columns (R-VER): {@code prepareMs} = building the plan incl. loading or computing the
     * evaluation cache; {@code chSteps}/{@code lsSteps} = completed steps of the construction heuristic / local
     * search phase (a step is one accepted move; it is not the number of evaluated moves); {@code lsBestStep} = the
     * local search step of the last improvement (-1 none); {@code scoreCalcs} = score calculations of all phases.
     */
    public record Outcome(long initHard, long initSoft, long hard, long soft, long timeMs, long timeToBestMs,
                          long moves, long movesPerSec, List<TowerOption> layout, int price, BattleResult battle,
                          long prepareMs, long chSteps, long lsSteps, long lsBestStep, long scoreCalcs) {
        public Outcome(long initHard, long initSoft, long hard, long soft, long timeMs, long timeToBestMs,
                       long moves, long movesPerSec, List<TowerOption> layout, int price, BattleResult battle) {
            this(initHard, initSoft, hard, soft, timeMs, timeToBestMs, moves, movesPerSec, layout, price, battle,
                    0, 0, 0, -1, 0);
        }
    }

    private static final Map<String, String> SHORT = Map.of("LA", "LATE_ACCEPTANCE", "HC", "HILL_CLIMBING",
            "TS", "TABU_SEARCH", "SA", "SIMULATED_ANNEALING");

    /** Runs one configuration on a fresh plan of {@code scenario}. */
    public static Outcome run(Scenario scenario, Run r) {
        long prepStart = System.nanoTime();
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario, r.weights());
        long prepareMs = (System.nanoTime() - prepStart) / 1_000_000;
        boolean chOnly = r.algorithm().equals("CH_ONLY");
        boolean initOnly = r.algorithm().equals("INIT_ONLY");
        SolverConfig config = (chOnly || initOnly ? Algorithm.LATE_ACCEPTANCE : Algorithm.valueOf(r.algorithm()))
                .config(r.weights().mode()).withRandomSeed(r.seed());
        r.neighborhood().apply(config);
        long initHard = 0, initSoft;
        switch (r.init()) {
            case "CH" -> initSoft = Long.MIN_VALUE;   // filled from the construction heuristic below
            case "GREEDY" -> {
                InitialSolutions.greedy(plan);
                initSoft = InitialSolutions.softScore(plan);
            }
            case "RANDOM" -> {
                InitialSolutions.random(plan, r.seed());
                initSoft = InitialSolutions.softScore(plan);
            }
            default -> throw new IllegalArgumentException("unknown init " + r.init());
        }
        if (initOnly) {   // the GREEDY / RANDOM layout itself, no solver phase (baseline)
            if (r.init().equals("CH")) {
                throw new IllegalArgumentException("INIT_ONLY needs GREEDY or RANDOM; CH alone is CH_ONLY");
            }
            List<TowerOption> layout = plan.getPlacements().stream().filter(TowerPlacement::isActive)
                    .map(TowerPlacement::getOption).toList();
            BattleResult battle = new BattleSimulator(scenario, layout).runFullBattle(false);
            return new Outcome(0, initSoft, 0, initSoft, 0, 0, 0, 0, layout, plan.getTotalPrice(), battle,
                    prepareMs, 0, 0, -1, 0);
        }
        if (chOnly) {
            config.setPhaseConfigList(new ArrayList<>(config.getPhaseConfigList().stream()
                    .filter(ConstructionHeuristicPhaseConfig.class::isInstance).toList()));
        } else if (!r.init().equals("CH")) {
            config.setPhaseConfigList(new ArrayList<>(config.getPhaseConfigList().stream()
                    .filter(LocalSearchPhaseConfig.class::isInstance).toList()));
        }
        TerminationConfig t = new TerminationConfig();
        if (!chOnly) {
            if (r.control().equals("time")) {
                t.setSpentLimit(Duration.ofSeconds(r.limit()));
            } else {
                t.setMoveCountLimit(r.limit());
            }
        }
        config.setTerminationConfig(t);
        Solver<DefensePlan> solver = SolverFactory.<DefensePlan>create(config).buildSolver();
        AtomicLong lastBest = new AtomicLong();
        long[] chScore = {Long.MIN_VALUE, 0};
        solver.addEventListener(e -> {
            lastBest.set(e.getTimeMillisSpent());
            if (chScore[0] == Long.MIN_VALUE && e.isNewBestSolutionInitialized()) {
                var s = (ai.timefold.solver.core.api.score.HardSoftScore) e.getNewBestScore();
                chScore[0] = s.softScore();
                chScore[1] = s.hardScore();
            }
        });
        DefaultSolver<DefensePlan> ds = (DefaultSolver<DefensePlan>) solver;
        PhaseSteps steps = new PhaseSteps();
        ds.addPhaseLifecycleListener(steps);
        DefensePlan solved = solver.solve(plan);
        if (r.init().equals("CH")) {
            // the first initialised best solution is the construction heuristic's result
            initSoft = chScore[0] == Long.MIN_VALUE ? solved.getScore().softScore() : chScore[0];
            initHard = chScore[0] == Long.MIN_VALUE ? solved.getScore().hardScore() : chScore[1];
        }
        List<TowerOption> layout = solved.getPlacements().stream().filter(TowerPlacement::isActive)
                .map(TowerPlacement::getOption).toList();
        BattleResult battle = new BattleSimulator(scenario, layout).runFullBattle(false);
        return new Outcome(initHard, initSoft, solved.getScore().hardScore(), solved.getScore().softScore(),
                ds.getTimeMillisSpent(), lastBest.get(), ds.getMoveEvaluationCount(), ds.getMoveEvaluationSpeed(),
                layout, solved.getTotalPrice(), battle, prepareMs, steps.ch, steps.ls, steps.lsBest,
                ds.getScoreCalculationCount());
    }

    /** Counts completed steps per phase type (Timefold impl listener; the public API has no step counts). */
    static final class PhaseSteps implements ai.timefold.solver.core.impl.phase.event.PhaseLifecycleListener<DefensePlan> {
        long ch;
        long ls;
        long lsBest = -1;

        @Override
        public void phaseEnded(ai.timefold.solver.core.impl.phase.scope.AbstractPhaseScope<DefensePlan> p) {
            String kind = p.getClass().getSimpleName();
            if (kind.startsWith("ConstructionHeuristic")) {
                ch += p.getNextStepIndex();
            } else if (kind.startsWith("LocalSearch")) {
                ls += p.getNextStepIndex();
                lsBest = p.getBestSolutionStepIndex();
            }
        }

        @Override
        public void phaseStarted(ai.timefold.solver.core.impl.phase.scope.AbstractPhaseScope<DefensePlan> p) {
        }

        @Override
        public void stepStarted(ai.timefold.solver.core.impl.phase.scope.AbstractStepScope<DefensePlan> s) {
        }

        @Override
        public void stepEnded(ai.timefold.solver.core.impl.phase.scope.AbstractStepScope<DefensePlan> s) {
        }

        @Override
        public void solvingStarted(ai.timefold.solver.core.impl.solver.scope.SolverScope<DefensePlan> s) {
        }

        @Override
        public void solvingEnded(ai.timefold.solver.core.impl.solver.scope.SolverScope<DefensePlan> s) {
        }
    }

    public static String csv(Scenario s, String clazz, String split, Run r, Outcome o) {
        return String.join(",", r.tag(), s.id(), clazz, split, r.weightsName(), r.control(), Long.toString(r.limit()),
                r.algorithm(), r.init(), Long.toString(r.seed()), Long.toString(o.initHard()),
                Long.toString(o.initSoft()), Long.toString(o.hard()), Long.toString(o.soft()),
                Boolean.toString(o.hard() == 0), Long.toString(o.timeMs()), Long.toString(o.timeToBestMs()),
                Long.toString(o.moves()), Long.toString(o.movesPerSec()), Integer.toString(o.layout().size()),
                Integer.toString(o.price()), Integer.toString(s.budget()),
                Integer.toString(o.battle().wavesCompleted()), Integer.toString(o.battle().baseHpRemaining()),
                Integer.toString(o.battle().enemiesKilled()), Integer.toString(o.battle().enemiesLeaked()),
                o.layout().stream().map(TowerOption::getId).collect(Collectors.joining(";")),
                Long.toString(o.prepareMs()), Long.toString(o.chSteps()), Long.toString(o.lsSteps()),
                Long.toString(o.lsBestStep()), Long.toString(o.scoreCalcs()));
    }

    /** {@code S1=2,S4=1} → that weight vector (normalised mode); anything else is a preset/profile name. */
    public static EvaluationWeights weights(String spec) {
        if (!spec.contains("=")) {
            return EvaluationWeights.preset(spec);
        }
        Map<lv.towerdefense.domain.Criterion, Integer> w = new LinkedHashMap<>();
        for (String part : spec.split("[,;]")) {
            String[] kv = part.split("=");
            lv.towerdefense.domain.Criterion c = java.util.Arrays.stream(lv.towerdefense.domain.Criterion.values())
                    .filter(k -> k.name().startsWith(kv[0].trim() + "_")).findFirst().orElseThrow(
                            () -> new IllegalArgumentException("unknown criterion " + kv[0]));
            w.put(c, Integer.parseInt(kv[1].trim()));
        }
        return EvaluationWeights.normalized(w);
    }

    public static void main(String[] args) throws IOException {
        Map<String, String> opt = new LinkedHashMap<>();
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            if (args[i].startsWith("--")) {
                opt.put(args[i].substring(2), args[++i]);
            } else {
                files.add(Path.of(args[i]));
            }
        }
        Path out = Path.of(opt.getOrDefault("out", "benchmarks/results/run.csv"));
        String control = opt.getOrDefault("control", "time");
        Map<String, Long> limits = new LinkedHashMap<>();
        for (String kv : opt.getOrDefault("limit", "xs=5,s=10,m=15,l=20,xl=30").split(",")) {
            String[] p = kv.split("=");
            limits.put(p[0], Long.parseLong(p[1]));
        }
        List<String> algorithms = List.of(opt.getOrDefault("algorithms", "LA,HC,TS,SA").split(",")).stream()
                .map(a -> SHORT.getOrDefault(a, a)).toList();
        List<String> inits = List.of(opt.getOrDefault("inits", "CH").split(","));
        List<Long> seeds = List.of(opt.getOrDefault("seeds", "0,1,2,3,4").split(",")).stream()
                .map(Long::parseLong).toList();
        List<String> weightSpecs = new ArrayList<>(List.of(opt.getOrDefault("weights", "PROFILE_S1_S8").split("\\|")));
        if (opt.containsKey("weights-file")) {   // one spec per line (D3 candidates); '#' starts a comment
            weightSpecs.clear();
            for (String line : Files.readAllLines(Path.of(opt.get("weights-file")))) {
                String l = line.replaceAll("#.*", "").trim();
                if (!l.isEmpty()) {
                    weightSpecs.add(l);
                }
            }
        }
        int threads = Integer.parseInt(opt.getOrDefault("threads", "1"));
        if (threads > 1 && control.equals("time")) {
            throw new IllegalArgumentException("--threads > 1 only with --control moves (wall time must not share CPUs)");
        }
        String baseTag = opt.getOrDefault("tag", "run");
        List<Neighborhood> neighborhoods = List.of(opt.getOrDefault("neighborhoods", "FULL").split(",")).stream()
                .map(Neighborhood::parse).toList();
        Files.createDirectories(out.toAbsolutePath().getParent());
        java.util.Set<String> done = new java.util.HashSet<>();
        if (Files.exists(out)) {   // resume: skip rows already written
            for (String line : Files.readAllLines(out)) {
                String[] c = line.split(",", -1);
                if (c.length > 9 && !c[0].equals("tag")) {
                    done.add(String.join("|", c[0], c[1], c[4], c[5], c[6], c[7], c[8], c[9]));
                }
            }
        } else {
            Files.writeString(out, HEADER + "\n");
        }
        List<Runnable> tasks = new ArrayList<>();
        long wallStart = System.currentTimeMillis();
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8,
                StandardOpenOption.APPEND))) {
            for (Neighborhood nb : neighborhoods) {
            for (String weightsName : weightSpecs) {
                String tag = nb == Neighborhood.FULL ? baseTag : baseTag + "/" + nb;
                EvaluationWeights weights = weights(weightsName);
                for (Path f : files) {
                    Scenario s = InstanceProfiler.load(f);
                    String[] parts = s.id().split("-");   // d1-<class>-s<seed>
                    String clazz = parts.length >= 3 ? parts[1] : "other";
                    String split = parts.length >= 3 ? ScenarioGenerator.split(
                            Integer.parseInt(parts[2].substring(1))) : "other";
                    long limit = limits.getOrDefault(clazz, limits.values().iterator().next());
                    for (String alg : algorithms) {
                        for (String init : alg.equals("CH_ONLY") ? List.of("CH") : inits) {
                            boolean deterministic = alg.equals("CH_ONLY") || (alg.equals("INIT_ONLY")
                                    && init.equals("GREEDY"));
                            for (long seed : deterministic ? List.of(0L) : seeds) {
                                Run r = new Run(tag, weightsName.replace(',', ';'), weights, control, limit, alg,
                                        init, seed, nb);
                                String key = String.join("|", tag, s.id(), r.weightsName(), control,
                                        Long.toString(limit), alg, init, Long.toString(seed));
                                if (done.contains(key)) {
                                    continue;
                                }
                                tasks.add(() -> {
                                    Outcome o = run(s, r);
                                    synchronized (w) {
                                        w.println(csv(s, clazz, split, r, o));
                                        w.flush();
                                    }
                                    System.out.printf(Locale.ROOT, "%s %s %s %s seed %d: soft %d, %d waves, %d moves%n",
                                            s.id(), r.weightsName(), alg, init, seed, o.soft(),
                                            o.battle().wavesCompleted(), o.moves());
                                });
                            }
                        }
                    }
                }
            }
            }
            if (threads <= 1) {
                tasks.forEach(Runnable::run);
            } else {   // independent move-limited runs (reproducible per seed whatever the CPU load)
                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
                List<java.util.concurrent.Future<?>> futures = tasks.stream().<java.util.concurrent.Future<?>>map(
                        pool::submit).toList();
                try {
                    for (var fu : futures) {
                        fu.get();
                    }
                } catch (InterruptedException | java.util.concurrent.ExecutionException e) {
                    throw new IllegalStateException(e);
                } finally {
                    pool.shutdown();
                }
            }
        }
        RunManifest.write(Path.of(out + ".env.json"), args, threads, tasks.size(), wallStart,
                System.currentTimeMillis());
    }
}
