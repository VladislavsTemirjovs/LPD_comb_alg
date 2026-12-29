package lv.towerdefense.api;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.ScoreAnalysisFetchPolicy;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolutionUpdatePolicy;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.solver.DefensePlanFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Whether Timefold Enterprise features this service uses can be loaded, i.e. whether a valid license was supplied.
 * Solving works without a license, but score analysis ({@code /api/evaluate}, {@code /api/jobs/{id}/analysis}) is a
 * commercial feature. Probed once by analysing a small plan; the license itself is never read here.
 */
@Component
public class TimefoldFeatures {

    private static final Logger LOG = LoggerFactory.getLogger(TimefoldFeatures.class);
    static final String NO_LICENSE = "Timefold Enterprise license not found or not valid: score analysis "
            + "(evaluate, constraint analysis) is unavailable; solving and the battle simulation work. "
            + "Supply the license at start (TIMEFOLD_LICENSE_PATH or TIMEFOLD_LICENSE), see README.";

    /** Status for the UI: {@code scoreAnalysis} false → show {@code message} as a warning. */
    public record Info(boolean scoreAnalysis, String message) {
    }

    private final SolutionManager<DefensePlan, HardSoftScore> solutionManager;
    private final ScenarioCatalog scenarios;
    private volatile Info info;

    public TimefoldFeatures(SolutionManager<DefensePlan, HardSoftScore> solutionManager, ScenarioCatalog scenarios) {
        this.solutionManager = solutionManager;
        this.scenarios = scenarios;
    }

    /** True for the exception Timefold throws when an Enterprise feature is requested without a valid license. */
    public static boolean isCommercialFeatureError(Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof IllegalStateException && t.getMessage() != null
                    && t.getMessage().contains("commercial feature")) {
                return true;
            }
        }
        return false;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void logAtStartup() {
        if (!info().scoreAnalysis()) {
            LOG.warn(NO_LICENSE);
        }
    }

    /** The probe result (computed once). */
    public Info info() {
        Info i = info;
        if (i == null) {
            synchronized (this) {
                if (info == null) {
                    info = probe();
                }
                i = info;
            }
        }
        return i;
    }

    private Info probe() {
        try {
            DefensePlan plan = DefensePlanFactory.fromScenario(scenarios.list().stream().findFirst()
                    .map(s -> scenarios.get(s.id())).orElseThrow(), SolveJobService.parseWeights("S1"), false);
            solutionManager.analyze(plan, ScoreAnalysisFetchPolicy.FETCH_SHALLOW, SolutionUpdatePolicy.UPDATE_ALL);
            return new Info(true, null);
        } catch (RuntimeException e) {
            if (isCommercialFeatureError(e)) {
                return new Info(false, NO_LICENSE);
            }
            LOG.warn("score analysis probe failed: {}", e.getClass().getSimpleName());
            return new Info(false, "Score analysis is unavailable (" + e.getClass().getSimpleName() + ").");
        }
    }
}
