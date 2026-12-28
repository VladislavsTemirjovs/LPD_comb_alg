package lv.towerdefense.evaluation;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.simulation.WaveEffectiveness;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Two-level cache of {@link WaveTable}s keyed by their signature: RAM (process-wide) and, if a directory is configured
 * (system property {@value #DIR_PROPERTY} or environment variable {@value #DIR_ENV}), a JSON file
 * {@code <dir>/<signature>.wave.json}. A file whose stored signature or schema does not match is ignored and
 * recomputed. The values never depend on the cache level, only the reported source and timing do.
 */
public final class WaveTableCache {

    public static final String DIR_PROPERTY = "td.cache.dir";
    public static final String DIR_ENV = "TD_CACHE_DIR";

    /** Where a table came from in one {@link #get} call. */
    public enum Source { COMPUTED, RAM, FILE }

    /**
     * Provenance of the table a plan uses (reported separately from solving time, CLAUDE.md rule 8).
     *
     * @param millis time of this call: simulation time if COMPUTED, file read time if FILE, ~0 if RAM
     */
    public record Info(String signature, Source source, long millis, long computeMillis, int simulations,
                       long approxBytes, String file) {
    }

    public record Result(WaveTable table, Info info) {
    }

    private static final Map<String, WaveTable> RAM = new ConcurrentHashMap<>();
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private WaveTableCache() {
    }

    public static Path configuredDir() {
        String d = System.getProperty(DIR_PROPERTY);
        if (d == null || d.isBlank()) {
            d = System.getenv(DIR_ENV);
        }
        return d == null || d.isBlank() ? null : Path.of(d);
    }

    public static Result get(Scenario scenario, List<TowerOption> options, WaveEffectiveness eff) {
        return get(scenario, options, eff, configuredDir());
    }

    public static Result get(Scenario scenario, List<TowerOption> options, WaveEffectiveness eff, Path dir) {
        long start = System.nanoTime();
        String sig = WaveTable.signature(scenario, WaveTable.wavesOf(scenario), eff);
        WaveTable t = RAM.get(sig);
        if (t != null) {
            return result(t, Source.RAM, start, null);
        }
        Path file = dir == null ? null : dir.resolve(sig + ".wave.json");
        if (file != null && Files.isRegularFile(file)) {
            try {
                WaveTable loaded = MAPPER.readValue(file.toFile(), WaveTable.class);
                if (sig.equals(loaded.signature()) && WaveTable.SCHEMA.equals(loaded.schema())) {
                    RAM.put(sig, loaded);
                    return result(loaded, Source.FILE, start, file);
                }
            } catch (RuntimeException e) {
                // unreadable or foreign file: recompute and overwrite below
            }
        }
        t = WaveTable.compute(scenario, options, eff);
        RAM.put(sig, t);
        boolean written = file != null && write(t, file);
        return result(t, Source.COMPUTED, start, written ? file : null);
    }

    private static boolean write(WaveTable t, Path file) {
        return writeAtomically(file, tmp -> MAPPER.writeValue(tmp.toFile(), t));
    }

    /** Body that writes a cache file's content to the given temporary path. */
    interface CacheWriter {
        void write(Path tmp) throws IOException;
    }

    /**
     * Best-effort cache write: a uniquely named temporary file in the same directory, then an atomic rename. The
     * file cache is optional, so a failure (e.g. another process writing or reading the same signature at the same
     * moment, which Windows refuses to replace) only loses the file: the table stays in RAM and solving goes on. A
     * file that another process wrote meanwhile has the same signature and therefore the same content.
     *
     * @return true if {@code file} now exists
     */
    static boolean writeAtomically(Path file, CacheWriter body) {
        Path tmp = null;
        try {
            Files.createDirectories(file.getParent());
            tmp = Files.createTempFile(file.getParent(), file.getFileName().toString(), ".tmp");
            body.write(tmp);
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            if (tmp != null) {
                try {
                    Files.deleteIfExists(tmp);
                } catch (IOException ignored) {
                    // leave the temporary file; it is never read
                }
            }
            return Files.isRegularFile(file);
        }
    }

    private static Result result(WaveTable t, Source source, long start, Path file) {
        long millis = (System.nanoTime() - start) / 1_000_000;
        return new Result(t, new Info(t.signature(), source, millis, t.computeMillis(), t.simulations(),
                t.approxBytes(), file == null ? null : file.toString()));
    }

    /** Empties the RAM level (tests). */
    public static void clearMemory() {
        RAM.clear();
    }
}
