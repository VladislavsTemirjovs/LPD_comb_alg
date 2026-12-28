package lv.towerdefense.bench;

import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.evaluation.WaveTableCache;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.DefensePlanFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * D1/D5 — precompute cost and a difficulty probe per dataset instance: wave table (S4/S5) and sparse pair table (S8)
 * times and simulation counts, heap after precompute, then one short reference solve (Late Acceptance,
 * PROFILE_S1_S8, seed 0) and the independent 50-wave battle of its layout. The probe only shows whether an instance
 * is trivial (every layout survives 50 waves) or hopeless; it is not a benchmark.
 * <p>
 * {@code InstanceProfiler <seconds> <scenario.json>...}; set {@code -Dtd.cache.dir=...} to keep the tables.
 */
public final class InstanceProfiler {

    private InstanceProfiler() {
    }

    public static Scenario load(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return ScenarioLoader.load(in);
        }
    }

    public static void main(String[] args) throws IOException {
        long seconds = Long.parseLong(args[0]);
        System.out.println("id,options,pathCells,waveSource,waveComputeMs,waveSims,pairSource,pairComputeMs,pairSims,"
                + "pairs,heapMb,bestScore,towers,price,budget,wavesCompleted,baseHp");
        for (int i = 1; i < args.length; i++) {
            Scenario s = load(Path.of(args[i]));
            DefensePlan plan = DefensePlanFactory.fromScenario(s, EvaluationWeights.preset("PROFILE_S1_S8"));
            Runtime rt = Runtime.getRuntime();
            rt.gc();
            long heapMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
            WaveTableCache.Info w = plan.getWaveTableInfo(), p = plan.getPairTableInfo();
            SolverConfig cfg = SolverConfig.createFromXmlResource("solverConfig.xml")
                    .withTerminationConfig(new TerminationConfig().withSpentLimit(java.time.Duration.ofSeconds(seconds)));
            DefensePlan solved = SolverFactory.<DefensePlan>create(cfg).buildSolver().solve(plan);
            List<TowerOption> layout = solved.getPlacements().stream().filter(TowerPlacement::isActive)
                    .map(TowerPlacement::getOption).toList();
            BattleResult b = new BattleSimulator(s, layout).runFullBattle(false);
            long pathCells = s.map().routes().stream().flatMap(r -> r.cells().stream()).distinct().count();
            System.out.println(String.format(Locale.ROOT, "%s,%d,%d,%s,%d,%d,%s,%d,%d,%d,%d,%s,%d,%d,%d,%d,%d",
                    s.id(), plan.getTowerOptions().size() - 1, pathCells, w.source(), w.computeMillis(),
                    w.simulations(), p.source(), p.computeMillis(), p.simulations(), plan.getSynergyPairs().size(),
                    heapMb, solved.getScore(), layout.size(), solved.getTotalPrice(), s.budget(), b.wavesCompleted(),
                    b.baseHpRemaining()));
        }
    }
}
