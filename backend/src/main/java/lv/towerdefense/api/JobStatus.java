package lv.towerdefense.api;

import java.time.Instant;

/**
 * State of one solver job, as returned by {@code GET /api/jobs/{id}} (polling contract, C1).
 *
 * @param phase         QUEUED (waiting for a solver thread) → PREPARING (building options, wave/pair tables) →
 *                      SOLVING → DONE (a termination limit was reached) | STOPPED (stopped by the client) | FAILED
 * @param solverStatus  Timefold's own status: SOLVING_SCHEDULED, SOLVING_ACTIVE or NOT_SOLVING
 * @param bestScore     best score so far ({@code null} before the first initialised solution)
 * @param bestUpdates   number of new-best-solution events received
 * @param prepareMillis precomputation time (geometry, wave table, pair table), separate from solving time
 * @param solvingMillis time spent by the solver (Timefold's solving duration), 0 before it starts
 * @param algorithm     local search metaheuristic of the job
 * @param budget        effective budget (after a C3 override)
 * @param maxTowers     effective tower count (after a C3 override)
 */
public record JobStatus(String jobId, String scenarioId, String weights, String algorithm, int budget, int maxTowers,
                        String phase, String solverStatus,
                        String bestScore, Boolean feasible, int bestUpdates, Instant createdAt, Instant endedAt,
                        long prepareMillis, long solvingMillis, long moveEvaluationCount, long moveEvaluationSpeed,
                        int spentLimitSeconds, int unimprovedSpentLimitSeconds, String error) {
}
