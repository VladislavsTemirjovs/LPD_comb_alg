package lv.towerdefense.api;

import lv.towerdefense.domain.TargetPriority;
import tools.jackson.databind.JsonNode;

import java.util.Map;

/**
 * Body of {@code POST /api/jobs}. Exactly one of {@code scenarioId} (a built-in scenario,
 * {@code classpath:scenarios/<id>.json}) or {@code scenario} (an inline scenario JSON, schema v2) is required.
 *
 * @param weights                    a preset or profile name ({@code PROFILE_S1_S8}, {@code EQUAL_R2}, …) or a single
 *                                   criterion {@code S1}…{@code S8} (raw); default {@value SolveJobService#DEFAULT_WEIGHTS}
 * @param spentLimitSeconds          wall-clock limit, 1…{@value SolveJobService#MAX_SECONDS}; default from solverConfig.xml (30 s)
 * @param unimprovedSpentLimitSeconds stop earlier after this many seconds without a better score; default 5 s
 * @param fullPairs                  S8 only: simulate every feasible pair instead of the sparse candidates
 * @param algorithm                  local search: AUTO (default; Tabu Search on maps of at most
 *                                   {@value lv.towerdefense.solver.Algorithm#AUTO_TABU_MAX_CELLS} cells, else Simulated
 *                                   Annealing; the job status names the one used), LATE_ACCEPTANCE, HILL_CLIMBING,
 *                                   TABU_SEARCH, SIMULATED_ANNEALING (C3)
 * @param budget                     overrides the scenario's budget (C3), 0…1 000 000
 * @param maxTowers                  overrides the scenario's tower count (C3), 1…buildable cells
 * @param targeting                  per tower type target priority, merged over the scenario's (C3; never optimised)
 * @param towerLimits                U1: tower type id → most towers of that type (0 = do not use); missing type =
 *                                   unlimited; enforced as hard rule H4
 */
public record SolveRequest(String scenarioId, JsonNode scenario, String weights, Integer spentLimitSeconds,
                           Integer unimprovedSpentLimitSeconds, Boolean fullPairs, String algorithm, Integer budget,
                           Integer maxTowers, Map<String, TargetPriority> targeting,
                           Map<String, Integer> towerLimits) {

    /** C1 form (no C3 settings). */
    public SolveRequest(String scenarioId, JsonNode scenario, String weights, Integer spentLimitSeconds,
                        Integer unimprovedSpentLimitSeconds, Boolean fullPairs) {
        this(scenarioId, scenario, weights, spentLimitSeconds, unimprovedSpentLimitSeconds, fullPairs, null, null,
                null, null, null);
    }
}
