package lv.towerdefense.api;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.analysis.ScoreAnalysis;
import ai.timefold.solver.core.api.score.stream.DefaultConstraintJustification;
import ai.timefold.solver.core.api.solver.ScoreAnalysisFetchPolicy;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolutionUpdatePolicy;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.simulation.BattleReplay;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.simulation.WaveMetrics;
import lv.towerdefense.solver.DefensePlanFactory;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * C2 — evaluation of a given layout (manual placement or a job's best solution) with Timefold's own score analysis,
 * and an independent battle simulation of a layout. Neither runs the solver.
 */
@Service
public class LayoutService {

    /** At most this many matches are listed per constraint (the count is always exact). */
    static final int MAX_MATCHES = 50;

    /**
     * A layout to evaluate: a scenario (built-in id or inline), weights as for a job and the built towers as option
     * ids {@code <cellId>/<towerType>} (e.g. {@code c3-3/cannon}); at most maxTowers of them. budget, maxTowers and
     * targeting override the scenario's as for a job (C3).
     */
    public record LayoutRequest(String scenarioId, JsonNode scenario, String weights, List<String> towers,
                                Integer budget, Integer maxTowers,
                                Map<String, lv.towerdefense.domain.TargetPriority> targeting,
                                Map<String, Integer> towerLimits) {
    }

    /**
     * A layout to simulate; {@code wave} = one independent wave (fresh base, GAME_RULES §4.2), {@code null} = the full
     * battle 1…50; {@code events} = also return the replay document with the timestamped event log.
     */
    public record SimulateRequest(String scenarioId, JsonNode scenario, List<String> towers, Integer wave,
                                  Boolean events, Integer budget, Integer maxTowers,
                                  Map<String, lv.towerdefense.domain.TargetPriority> targeting,
                                  Map<String, Integer> towerLimits) {
    }

    /** One match of a constraint: its score and the tower slots it is about ({@code slot=option}). */
    public record MatchScore(String score, List<String> facts) {
    }

    /** Timefold's analysis of one constraint; hard constraints explain an infeasible layout. */
    public record ConstraintScore(String constraint, long hard, long soft, int matchCount,
                                  List<MatchScore> matches) {
    }

    /** The full explanation: the criteria report (S1–S8, routes, pairs, towers) and the per-constraint analysis. */
    public record LayoutEvaluation(SolutionReport report, List<ConstraintScore> constraints) {
    }

    /** Independent wave effectiveness of the layout on the representative waves (what S4/S5 are built from). */
    public record RepresentativeWave(int wave, int baseDamage, int potentialLeakDamage, int killed, int enemies,
                                     double preventedFraction, double usefulFraction, double effectiveness) {
    }

    public record SimulationResponse(String scenarioId, List<String> towers, BattleResult result,
                                     List<RepresentativeWave> representativeWaves, BattleReplay replay) {
    }

    private final ScenarioCatalog scenarios;
    private final SolutionManager<DefensePlan, HardSoftScore> solutionManager;

    public LayoutService(ScenarioCatalog scenarios, SolutionManager<DefensePlan, HardSoftScore> solutionManager) {
        this.scenarios = scenarios;
        this.solutionManager = solutionManager;
    }

    /**
     * Places the towers into the plan's slots in the given order (the rest stay EMPTY) and explains the score. A
     * layout that breaks H1/H2 is evaluated, not rejected: its hard constraints show what is wrong.
     */
    public LayoutEvaluation evaluate(LayoutRequest r) {
        if (r == null) {
            throw new IllegalArgumentException("give exactly one of scenarioId or scenario");
        }
        Scenario scenario = ScenarioCatalog.withOverrides(scenarios.resolve(r.scenarioId(), r.scenario()),
                r.budget(), r.maxTowers(), r.targeting());
        EvaluationWeights weights = SolveJobService.parseWeights(r.weights());
        if (weights.weight(lv.towerdefense.domain.Criterion.S8_SYNERGY) > 0 && scenario.rules() == null) {
            throw new IllegalArgumentException("S8 needs game rules; scenario " + scenario.id() + " has none");
        }
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario, weights, false);
        plan.setTypeLimits(lv.towerdefense.domain.TowerTypeLimits.of(r.towerLimits(), scenario.towerTypes()));
        List<TowerOption> chosen = options(plan.getTowerOptions(), r.towers());
        if (chosen.size() > plan.getPlacements().size()) {
            throw new IllegalArgumentException(chosen.size() + " towers > maxTowers " + plan.getMaxTowers());
        }
        for (int i = 0; i < chosen.size(); i++) {
            plan.getPlacements().get(i).setOption(chosen.get(i));
        }
        return explain(plan, SolutionUpdatePolicy.UPDATE_ALL);
    }

    /** Explains a plan that already has its score (a job's best solution); the plan is not changed. */
    public LayoutEvaluation explainSolved(DefensePlan plan) {
        return explain(plan, SolutionUpdatePolicy.NO_UPDATE);
    }

    private LayoutEvaluation explain(DefensePlan plan, SolutionUpdatePolicy update) {
        ScoreAnalysis<HardSoftScore> analysis;
        try {
            analysis = solutionManager.analyze(plan, ScoreAnalysisFetchPolicy.FETCH_ALL, update);
        } catch (RuntimeException e) {
            if (TimefoldFeatures.isCommercialFeatureError(e)) {
                throw new LicenseRequiredException();
            }
            throw e;
        }
        List<ConstraintScore> constraints = analysis.constraintMap().values().stream()
                .map(a -> new ConstraintScore(a.constraintRef().id(), a.score().hardScore(),
                        a.score().softScore(), a.matchCount(),
                        a.matches() == null ? List.of() : a.matches().stream()
                                .sorted(Comparator.comparing(m -> m.score()))
                                .limit(MAX_MATCHES)
                                .map(m -> new MatchScore(m.score().toString(), facts(m.justification())))
                                .toList()))
                .sorted(Comparator.comparing(ConstraintScore::constraint))
                .toList();
        return new LayoutEvaluation(SolutionReport.from(plan), constraints);
    }

    private static List<String> facts(Object justification) {
        if (!(justification instanceof DefaultConstraintJustification j)) {
            return List.of(String.valueOf(justification));
        }
        return j.getFacts().stream()
                .filter(f -> f instanceof TowerPlacement || f instanceof TowerOption)
                .map(Object::toString)
                .toList();
    }

    /**
     * Runs the deterministic battle simulator on a feasible layout (distinct cells, within maxTowers and budget).
     */
    public SimulationResponse simulate(SimulateRequest r) {
        if (r == null) {
            throw new IllegalArgumentException("give exactly one of scenarioId or scenario");
        }
        Scenario scenario = ScenarioCatalog.withOverrides(scenarios.resolve(r.scenarioId(), r.scenario()),
                r.budget(), r.maxTowers(), r.targeting());
        if (scenario.rules() == null) {
            throw new IllegalArgumentException("scenario " + scenario.id() + " has no game rules to simulate");
        }
        int waves = scenario.rules().waves().waves();
        if (r.wave() != null && (r.wave() < 1 || r.wave() > waves)) {
            throw new IllegalArgumentException("wave must be in 1.." + waves + ", was " + r.wave());
        }
        List<TowerOption> layout = options(DefensePlanFactory.fromScenario(scenario).getTowerOptions(), r.towers());
        Set<String> cells = new HashSet<>();
        int price = 0;
        for (TowerOption o : layout) {
            if (!cells.add(o.getCell().id())) {
                throw new IllegalArgumentException("two towers on cell " + o.getCell().id());
            }
            price += o.getPrice();
        }
        if (layout.size() > scenario.maxTowers()) {
            throw new IllegalArgumentException(layout.size() + " towers > maxTowers " + scenario.maxTowers());
        }
        if (price > scenario.budget()) {
            throw new IllegalArgumentException("price " + price + " > budget " + scenario.budget());
        }
        var typeLimits = lv.towerdefense.domain.TowerTypeLimits.of(r.towerLimits(), scenario.towerTypes());
        if (typeLimits.excess(layout) > 0) {
            throw new IllegalArgumentException("the layout exceeds the tower type limits " + typeLimits.maxByType());
        }
        BattleSimulator sim = new BattleSimulator(scenario, layout);
        boolean events = Boolean.TRUE.equals(r.events());
        BattleResult result = r.wave() == null ? sim.runFullBattle(events) : sim.runIndependentWave(r.wave(), events);
        List<RepresentativeWave> rep = new ArrayList<>();
        for (WaveMetrics m : sim.evaluateWaves(BattleSimulator.REPRESENTATIVE_WAVES)) {
            rep.add(new RepresentativeWave(m.wave(), m.baseDamage(), m.potentialLeakDamage(), m.killed(), m.enemies(),
                    m.preventedFraction(), m.usefulFraction(), WaveEffectiveness.INITIAL.of(m)));
        }
        return new SimulationResponse(scenario.id(), layout.stream().map(TowerOption::getId).toList(),
                result.withoutEvents(), rep, events ? BattleReplay.of(sim, result) : null);
    }

    /** Option ids → the plan's options (EMPTY excluded); unknown ids are a bad request. */
    private static List<TowerOption> options(List<TowerOption> all, List<String> ids) {
        Map<String, TowerOption> byId = all.stream().filter(o -> !o.isEmpty())
                .collect(Collectors.toMap(TowerOption::getId, Function.identity()));
        List<TowerOption> out = new ArrayList<>();
        for (String id : ids == null ? List.<String>of() : ids) {
            TowerOption o = byId.get(id == null ? null : id.trim());
            if (o == null) {
                throw new IllegalArgumentException("unknown tower option '" + id
                        + "' (expected <cellId>/<towerType> on a buildable cell, e.g. c3-3/cannon)");
            }
            out.add(o);
        }
        return out;
    }
}
