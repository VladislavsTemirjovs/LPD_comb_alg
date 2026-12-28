package lv.towerdefense.evaluation;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.simulation.WaveEffectiveness;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * RAM + optional file cache of {@link PairTable}s ({@code <dir>/<signature>.pairs.json}, same directory setting as
 * {@link WaveTableCache}). The signature chains the wave table's signature, so any change of scenario, rules,
 * targeting, simulator or {@code a} invalidates the pair table too.
 */
public final class PairTableCache {

    public record Result(PairTable table, WaveTableCache.Info info) {
    }

    private static final Map<String, PairTable> RAM = new ConcurrentHashMap<>();
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private PairTableCache() {
    }

    public static Result get(Scenario scenario, List<TowerOption> options, WaveTable waves, WaveEffectiveness eff,
                             boolean full) {
        return get(scenario, options, waves, eff, full, WaveTableCache.configuredDir());
    }

    public static Result get(Scenario scenario, List<TowerOption> options, WaveTable waves, WaveEffectiveness eff,
                             boolean full, Path dir) {
        long start = System.nanoTime();
        String sig = PairTable.signature(waves.signature(), full, PairTable.gapCells(scenario),
                PairTable.equalBeta(waves.waves().size()), scenario.budget());
        PairTable t = RAM.get(sig);
        if (t != null) {
            return result(t, WaveTableCache.Source.RAM, start, null);
        }
        Path file = dir == null ? null : dir.resolve(sig + ".pairs.json");
        if (file != null && Files.isRegularFile(file)) {
            try {
                PairTable loaded = MAPPER.readValue(file.toFile(), PairTable.class);
                if (sig.equals(loaded.signature()) && PairTable.SCHEMA.equals(loaded.schema())) {
                    RAM.put(sig, loaded);
                    return result(loaded, WaveTableCache.Source.FILE, start, file);
                }
            } catch (RuntimeException e) {
                // unreadable or foreign file: recompute and overwrite below
            }
        }
        t = PairTable.compute(scenario, options, waves, eff, full);
        RAM.put(sig, t);
        PairTable table = t;
        boolean written = file != null
                && WaveTableCache.writeAtomically(file, tmp -> MAPPER.writeValue(tmp.toFile(), table));
        return result(t, WaveTableCache.Source.COMPUTED, start, written ? file : null);
    }

    private static Result result(PairTable t, WaveTableCache.Source source, long start, Path file) {
        long millis = (System.nanoTime() - start) / 1_000_000;
        return new Result(t, new WaveTableCache.Info(t.signature(), source, millis, t.computeMillis(), t.simulations(),
                t.approxBytes(), file == null ? null : file.toString()));
    }

    public static void clearMemory() {
        RAM.clear();
    }
}
