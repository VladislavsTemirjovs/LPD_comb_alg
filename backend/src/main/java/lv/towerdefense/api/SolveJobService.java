package lv.towerdefense.api;

import ai.timefold.solver.core.api.solver.SolverConfigOverride;
import ai.timefold.solver.core.config.solver.termination.TerminationCompositionStyle;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import ai.timefold.solver.core.api.solver.SolverJob;
import ai.timefold.solver.core.api.solver.SolverManager;
import ai.timefold.solver.core.api.solver.SolverStatus;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.solver.Algorithm;
import lv.towerdefense.solver.DefensePlanFactory;
import ai.timefold.solver.core.api.solver.SolverFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * C1 — asynchronous solving through Timefold's {@link SolverManager}. A job is started, polled, read and stopped by
 * id; the server never blocks a request on solving.
 * <ul>
 *   <li>The problem is built inside the solver job ({@code problemFinder}), so the POST answers at once even when the
 *       wave/pair tables must be simulated first (phase PREPARING).</li>
 *   <li>Every new best solution event replaces the job's best plan; Timefold hands out a planning clone, so the
 *       stored plan is never mutated by the running solver.</li>
 *   <li>Stop = {@link SolverManager#terminateEarly}: the solver finishes the current step and emits the final best
 *       solution; the job ends in phase STOPPED. Termination limits are set per job by
 *       {@link SolverConfigOverride}.</li>
 *   <li>C3: the local search algorithm is chosen per job. LATE_ACCEPTANCE uses the Spring-configured manager
 *       ({@code solverConfig.xml}); every other variant gets its own {@link SolverManager}, created once from
 *       {@link Algorithm#config} and closed with the service.</li>
 *   <li>Jobs live in memory; at most {@value #MAX_KEPT_JOBS} finished jobs are kept (oldest removed first).</li>
 * </ul>
 */
@Service
public class SolveJobService implements DisposableBean {

    public static final String DEFAULT_WEIGHTS = "PROFILE_REG";
    public static final int MAX_SECONDS = 600;
    static final int DEFAULT_SECONDS = 30;
    static final int DEFAULT_UNIMPROVED_SECONDS = 5;
    static final int MAX_KEPT_JOBS = 50;

    /** Mutable state of one job; written by solver threads, read by request threads. */
    static final class Job {
        final String id;
        final String scenarioId;
        final String weightsName;
        final Scenario scenario;
        final EvaluationWeights weights;
        final boolean fullPairs;
        final int seconds;
        final int unimprovedSeconds;
        final Algorithm algorithm;
        final SolverManager<DefensePlan> manager;
        volatile lv.towerdefense.domain.TowerTypeLimits typeLimits = lv.towerdefense.domain.TowerTypeLimits.NONE;
        final Instant createdAt = Instant.now();
        volatile String phase = "QUEUED";
        volatile DefensePlan best;
        volatile int bestUpdates;
        volatile long prepareMillis;
        volatile Instant endedAt;
        volatile String error;
        volatile boolean stopRequested;
        volatile SolverJob<DefensePlan> solverJob;

        Job(String id, String scenarioId, String weightsName, Scenario scenario, EvaluationWeights weights,
            boolean fullPairs, int seconds, int unimprovedSeconds, Algorithm algorithm,
            SolverManager<DefensePlan> manager) {
            this.algorithm = algorithm;
            this.manager = manager;
            this.id = id;
            this.scenarioId = scenarioId;
            this.weightsName = weightsName;
            this.scenario = scenario;
            this.weights = weights;
            this.fullPairs = fullPairs;
            this.seconds = seconds;
            this.unimprovedSeconds = unimprovedSeconds;
        }
    }

    private final SolverManager<DefensePlan> solverManager;
    private final ScenarioCatalog scenarios;
    private final Map<String, Job> jobs = new ConcurrentHashMap<>();
    private final Map<String, SolverManager<DefensePlan>> otherManagers = new ConcurrentHashMap<>();

    /**
     * Optional lower bound on evaluated moves before a job may stop on its time limits (property
     * {@code td.jobs.min-evaluated-moves}, default 0 = off). With it the termination is
     * {@code (spentLimit OR unimprovedSpentLimit) AND moveCount >= N}: a slow or loaded machine runs longer
     * instead of returning a worse plan, so tests that check an exact optimum do not depend on CPU speed.
     * The best score is monotone and the solver is reproducible, so the result is at least as good as the
     * deterministic best after N moves. A stop request still ends the job at once.
     */
    private final long minEvaluatedMoves;

    public SolveJobService(SolverManager<DefensePlan> solverManager, ScenarioCatalog scenarios,
                           @org.springframework.beans.factory.annotation.Value("${td.jobs.min-evaluated-moves:0}")
                           long minEvaluatedMoves) {
        if (minEvaluatedMoves < 0) {
            throw new IllegalArgumentException("td.jobs.min-evaluated-moves must be >= 0");
        }
        this.minEvaluatedMoves = minEvaluatedMoves;
        this.solverManager = solverManager;
        this.scenarios = scenarios;
    }

    /**
     * Validates the request (scenario, weights, limits) synchronously and schedules the job.
     *
     * @throws IllegalArgumentException                          for a bad request (unknown scenario id, weights, limits)
     * @throws lv.towerdefense.scenario.InvalidScenarioException for an inline scenario that breaks a rule
     */
    public JobStatus start(SolveRequest r) {
        if (r == null) {
            throw new IllegalArgumentException("give exactly one of scenarioId or scenario");
        }
        Scenario scenario = ScenarioCatalog.withOverrides(scenarios.resolve(r.scenarioId(), r.scenario()),
                r.budget(), r.maxTowers(), r.targeting());
        Algorithm algorithm = Algorithm.resolve(r.algorithm(), scenario.map().width(), scenario.map().height());
        String weightsName = r.weights() == null || r.weights().isBlank() ? DEFAULT_WEIGHTS : r.weights();
        EvaluationWeights weights = parseWeights(weightsName);
        if (weights.weight(Criterion.S8_SYNERGY) > 0 && scenario.rules() == null) {
            throw new IllegalArgumentException("S8 needs game rules; scenario " + scenario.id() + " has none");
        }
        int seconds = limit("spentLimitSeconds", r.spentLimitSeconds(), DEFAULT_SECONDS);
        int unimproved = limit("unimprovedSpentLimitSeconds", r.unimprovedSpentLimitSeconds(),
                Math.min(DEFAULT_UNIMPROVED_SECONDS, seconds));
        Job job = new Job(UUID.randomUUID().toString(), scenario.id(), weightsName, scenario, weights,
                Boolean.TRUE.equals(r.fullPairs()), seconds, unimproved, algorithm, manager(algorithm, weights));
        job.typeLimits = lv.towerdefense.domain.TowerTypeLimits.of(r.towerLimits(), scenario.towerTypes());
        jobs.put(job.id, job);
        prune();
        job.solverJob = job.manager.solveBuilder()
                .withProblemId(job.id)
                .withProblemFinder(id -> prepare(job))
                .withConfigOverride(new SolverConfigOverride().withTerminationConfig(termination(seconds, unimproved)))
                .withSolverJobStartedEventConsumer(e -> job.phase = "SOLVING")
                .withBestSolutionEventConsumer(e -> {
                    job.best = e.solution();
                    job.bestUpdates++;
                })
                .withFinalBestSolutionEventConsumer(e -> {
                    job.best = e.solution();
                    job.endedAt = Instant.now();
                    job.phase = job.stopRequested ? "STOPPED" : "DONE";
                })
                .withExceptionHandler((id, t) -> {
                    job.error = t.getClass().getSimpleName() + ": " + t.getMessage();
                    job.endedAt = Instant.now();
                    job.phase = "FAILED";
                })
                .run();
        return status(job.id);
    }

    /** {@code spent OR unimproved}; with {@link #minEvaluatedMoves} also {@code AND moveCount >= N}. */
    TerminationConfig termination(int seconds, int unimproved) {
        TerminationConfig time = new TerminationConfig()
                .withSpentLimit(Duration.ofSeconds(seconds))
                .withUnimprovedSpentLimit(Duration.ofSeconds(unimproved));
        if (minEvaluatedMoves == 0) {
            return time;
        }
        return new TerminationConfig()
                .withTerminationCompositionStyle(TerminationCompositionStyle.AND)
                .withTerminationConfigList(List.of(time, new TerminationConfig().withMoveCountLimit(minEvaluatedMoves)));
    }

    private static DefensePlan prepare(Job job) {
        job.phase = "PREPARING";
        long t = System.nanoTime();
        DefensePlan plan = DefensePlanFactory.fromScenario(job.scenario, job.weights, job.fullPairs);
        plan.setTypeLimits(job.typeLimits);
        job.prepareMillis = (System.nanoTime() - t) / 1_000_000;
        return plan;
    }

    public JobStatus status(String jobId) {
        return toStatus(job(jobId));
    }

    public List<JobStatus> list() {
        return jobs.values().stream().sorted(Comparator.comparing((Job j) -> j.createdAt).reversed())
                .map(this::toStatus).toList();
    }

    /** The best plan itself (for score analysis); empty before the first initialised solution. */
    public java.util.Optional<DefensePlan> bestPlan(String jobId) {
        return java.util.Optional.ofNullable(job(jobId).best);
    }

    /** Best solution so far (also while solving); empty before the first initialised solution. */
    public java.util.Optional<SolutionReport> best(String jobId) {
        DefensePlan best = job(jobId).best;
        return java.util.Optional.ofNullable(best).map(SolutionReport::from);
    }

    /** Asks the solver to stop; the job reaches STOPPED once Timefold delivers the final best solution. */
    public JobStatus stop(String jobId) {
        Job job = job(jobId);
        if (job.endedAt == null) {
            job.stopRequested = true;
            job.manager.terminateEarly(job.id);
        }
        return toStatus(job);
    }

    private Job job(String jobId) {
        Job job = jobId == null ? null : jobs.get(jobId);
        if (job == null) {
            throw new NoSuchElementException("unknown job " + jobId);
        }
        return job;
    }

    private JobStatus toStatus(Job j) {
        SolverStatus s = j.manager.getSolverStatus(j.id);
        if (s == SolverStatus.NOT_SOLVING && j.stopRequested && j.endedAt == null
                && (j.phase.equals("QUEUED") || j.phase.equals("PREPARING"))) {
            // stopped before the solver started: Timefold cancels the job without a final best solution event
            j.endedAt = Instant.now();
            j.phase = "STOPPED";
        }
        DefensePlan best = j.best;
        SolverJob<DefensePlan> sj = j.solverJob;
        long solvingMillis = sj == null ? 0 : sj.getSolvingDuration().toMillis();
        return new JobStatus(j.id, j.scenarioId, j.weightsName, j.algorithm.name(), j.scenario.budget(),
                j.scenario.maxTowers(), j.phase, s.name(),
                best == null || best.getScore() == null ? null : best.getScore().toString(),
                best == null || best.getScore() == null ? null : best.getScore().hardScore() == 0,
                j.bestUpdates, j.createdAt, j.endedAt, j.prepareMillis, solvingMillis,
                sj == null ? 0 : sj.getMoveEvaluationCount(), sj == null ? 0 : sj.getMoveEvaluationSpeed(),
                j.seconds, j.unimprovedSeconds, j.error);
    }

    private SolverManager<DefensePlan> manager(Algorithm algorithm, EvaluationWeights weights) {
        if (algorithm == Algorithm.LATE_ACCEPTANCE) {
            return solverManager;
        }
        return otherManagers.computeIfAbsent(algorithm.variant(weights.mode()),
                k -> SolverManager.create(SolverFactory.<DefensePlan>create(algorithm.config(weights.mode()))));
    }

    @Override
    public void destroy() {
        otherManagers.values().forEach(SolverManager::close);
    }

    /** Drops the oldest finished jobs beyond {@value #MAX_KEPT_JOBS}; running jobs are never dropped. */
    private void prune() {
        List<Job> finished = new ArrayList<>(jobs.values().stream().filter(j -> j.endedAt != null).toList());
        finished.sort(Comparator.comparing(j -> j.createdAt));
        for (int i = 0; i < finished.size() - MAX_KEPT_JOBS; i++) {
            jobs.remove(finished.get(i).id);
        }
    }

    /** {@code S1}…{@code S8} = that criterion alone (raw); anything else is a preset/profile name. */
    static EvaluationWeights parseWeights(String name) {
        if (name == null || name.isBlank()) {
            return EvaluationWeights.preset(DEFAULT_WEIGHTS);
        }
        if (name.matches("S[1-8]")) {
            return EvaluationWeights.only(Arrays.stream(Criterion.values())
                    .filter(c -> c.name().startsWith(name + "_")).findFirst().orElseThrow());
        }
        return EvaluationWeights.preset(name);
    }

    private static int limit(String name, Integer value, int def) {
        int v = value == null ? def : value;
        if (v < 1 || v > MAX_SECONDS) {
            throw new IllegalArgumentException(name + " must be in 1.." + MAX_SECONDS + ", was " + v);
        }
        return v;
    }
}
