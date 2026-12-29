package lv.towerdefense.solver;

import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.localsearch.decider.acceptor.AcceptorType;
import ai.timefold.solver.core.config.localsearch.decider.acceptor.LocalSearchAcceptorConfig;
import ai.timefold.solver.core.config.localsearch.decider.forager.LocalSearchForagerConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;
import lv.towerdefense.domain.EvaluationWeights;

import java.util.List;

/**
 * Local search metaheuristic of phase 2. All four share {@code solverConfig.xml}: the same construction heuristic
 * (FIRST_FIT), neighbourhood (change, double change, SynergyMove), seed and termination; only the acceptor and forager
 * differ. Parameters are PROPOSED defaults (step C3) and are to be tuned and compared in D2.
 * <ul>
 *   <li>{@link #LATE_ACCEPTANCE} — the XML as is: late acceptance size 400, accepted count limit 1.</li>
 *   <li>{@link #HILL_CLIMBING} — accepts a move that does not worsen the score; first accepted move wins.</li>
 *   <li>{@link #TABU_SEARCH} — value tabu (an option assigned in the last {@value #VALUE_TABU_SIZE} steps may not be
 *       assigned again), best of {@value #TABU_ACCEPTED_COUNT} accepted moves per step. Entity tabu is not used:
 *       there are only maxTowers interchangeable slots.</li>
 *   <li>{@link #SIMULATED_ANNEALING} — starting temperature {@value #SA_TEMPERATURE_NORMALIZED} soft points for
 *       normalised weights (0.1 % of the score scale 10^6) and {@value #SA_TEMPERATURE_RAW} for raw single-criterion
 *       weights; accepted count limit 1.</li>
 * </ul>
 */
public enum Algorithm {
    LATE_ACCEPTANCE, HILL_CLIMBING, TABU_SEARCH, SIMULATED_ANNEALING;

    static final int VALUE_TABU_SIZE = 7;
    static final int TABU_ACCEPTED_COUNT = 1000;
    static final String SA_TEMPERATURE_NORMALIZED = "0hard/1000soft";
    static final String SA_TEMPERATURE_RAW = "0hard/1soft";

    /** Case-insensitive name; {@code null} or blank = {@link #LATE_ACCEPTANCE}. */
    public static Algorithm parse(String name) {
        if (name == null || name.isBlank()) {
            return LATE_ACCEPTANCE;
        }
        try {
            return valueOf(name.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("unknown algorithm '" + name + "', known: " + AUTO + ", "
                    + java.util.Arrays.toString(values()));
        }
    }

    /** Request value that lets the map size choose the algorithm (Q-D2-1); also used when none is given. */
    public static final String AUTO = "AUTO";

    /**
     * Largest map (width × height cells) solved with Tabu Search under {@link #AUTO}; larger maps use Simulated
     * Annealing. D2 (EXP-24/26) measured Tabu Search best on XS–M (≤ 16×16 = 256 cells) and Simulated Annealing best
     * on L–XL (≥ 24×24 = 576); nothing was measured in between, so this boundary (20×20) is PROPOSED.
     */
    public static final int AUTO_TABU_MAX_CELLS = 400;

    /** The algorithm {@link #AUTO} picks for a map of this size. */
    public static Algorithm forMapSize(int width, int height) {
        return (long) width * height <= AUTO_TABU_MAX_CELLS ? TABU_SEARCH : SIMULATED_ANNEALING;
    }

    /** Request value → algorithm: {@code null}, blank or {@link #AUTO} = {@link #forMapSize}, else {@link #parse}. */
    public static Algorithm resolve(String name, int width, int height) {
        return name == null || name.isBlank() || AUTO.equalsIgnoreCase(name.trim())
                ? forMapSize(width, height) : parse(name);
    }

    /** The configuration key of this algorithm for the given weight mode (SA's temperature depends on it). */
    public String variant(EvaluationWeights.Mode mode) {
        return this == SIMULATED_ANNEALING ? name() + "/" + mode : name();
    }

    /** {@code solverConfig.xml} with this algorithm's local search acceptor and forager. */
    public SolverConfig config(EvaluationWeights.Mode mode) {
        SolverConfig config = SolverConfig.createFromXmlResource("solverConfig.xml");
        if (this == LATE_ACCEPTANCE) {
            return config;
        }
        LocalSearchPhaseConfig ls = config.getPhaseConfigList().stream()
                .filter(LocalSearchPhaseConfig.class::isInstance).map(LocalSearchPhaseConfig.class::cast)
                .findFirst().orElseThrow();
        LocalSearchAcceptorConfig acceptor = new LocalSearchAcceptorConfig();
        LocalSearchForagerConfig forager = new LocalSearchForagerConfig().withAcceptedCountLimit(1);
        switch (this) {
            case HILL_CLIMBING -> acceptor.withAcceptorTypeList(List.of(AcceptorType.HILL_CLIMBING));
            case TABU_SEARCH -> {
                acceptor.withValueTabuSize(VALUE_TABU_SIZE);
                forager.withAcceptedCountLimit(TABU_ACCEPTED_COUNT);
            }
            case SIMULATED_ANNEALING -> acceptor.withSimulatedAnnealingStartingTemperature(
                    mode == EvaluationWeights.Mode.NORMALIZED ? SA_TEMPERATURE_NORMALIZED : SA_TEMPERATURE_RAW);
            default -> throw new IllegalStateException();
        }
        ls.setAcceptorConfig(acceptor);
        ls.setForagerConfig(forager);
        return config;
    }
}
