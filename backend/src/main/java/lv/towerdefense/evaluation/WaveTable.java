package lv.towerdefense.evaluation;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.simulation.WaveMetrics;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * B3 — immutable per-option independent-wave effectiveness table (EVALUATION_MODEL §4): for every tower option
 * {@code t} and representative wave {@code w}, the battle simulator plays wave {@code w} alone with only {@code t} built
 * and stores {@code E_w({t}) = a·prevented + (1 − a)·useful} plus both components. S4 = E_25, S5 = E_50; the other
 * waves (10, 35) are kept for sensitivity analysis and S8. Computed once per scenario before solving, never during a
 * move; {@link WaveTableCache} keeps it in RAM and optionally in a file named by its {@link #signature}.
 *
 * @param signature  SHA-256 of everything the values depend on (see {@link #signature(Scenario, List, WaveEffectiveness)})
 * @param waves      the evaluated waves, ascending
 * @param rows       one row per non-empty option, in option order
 * @param computeMillis wall time of the simulations that produced the table (0 is never stored for a computed table)
 */
public record WaveTable(String schema, String signature, String simulatorVersion, String rulesVersion,
                        String scenarioId, double a, List<Integer> waves, long computeMillis, int simulations,
                        List<Row> rows) {

    public static final String SCHEMA = "td-wave-table/1";
    public static final int S4_WAVE = 25;
    public static final int S5_WAVE = 50;
    /** Fixed-point unit of a stored effectiveness: E = 1 is {@value} (parts per million). */
    public static final int PPM = 1_000_000;

    /**
     * Values of one option, aligned with {@link #waves}.
     *
     * @param effectivenessPpm {@code round_half_up(PPM × E_w)}
     */
    public record Row(String optionId, List<Integer> effectivenessPpm, List<Double> prevented, List<Double> useful) {
    }

    private static final JsonMapper CANONICAL = JsonMapper.builder()
            .enable(MapperFeature.SORT_PROPERTIES_ALPHABETICALLY)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    /** The representative waves that exist in the scenario's wave schedule. */
    public static List<Integer> wavesOf(Scenario scenario) {
        int count = scenario.rules().waves().waves();
        return BattleSimulator.REPRESENTATIVE_WAVES.stream().filter(w -> w <= count).toList();
    }

    /**
     * Signature of the table's inputs: table schema, simulator version, the resolved scenario (map, routes, tower
     * types with stats, budget-independent targeting, rules catalog, route assignment) as canonical JSON, the waves and
     * {@code a}. Any change in rules, targeting or simulator version gives another signature (cache invalidation).
     */
    public static String signature(Scenario scenario, List<Integer> waves, WaveEffectiveness eff) {
        Map<String, Object> key = new LinkedHashMap<>();
        key.put("schema", SCHEMA);
        key.put("simulator", BattleSimulator.VERSION);
        key.put("map", scenario.map());
        key.put("towerTypes", scenario.towerTypes());
        key.put("targeting", scenario.targeting());
        key.put("rules", scenario.rules());
        key.put("routeAssignment", scenario.routeAssignment());
        key.put("waves", waves);
        key.put("a", eff.a());
        try {
            byte[] json = CANONICAL.writeValueAsString(key).getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * Plays every (option, wave) independently. Options are independent, so they run in parallel; each simulation is
     * deterministic, so the table does not depend on the thread count.
     */
    public static WaveTable compute(Scenario scenario, List<TowerOption> options, WaveEffectiveness eff) {
        List<Integer> waves = wavesOf(scenario);
        List<TowerOption> built = options.stream().filter(o -> !o.isEmpty()).toList();
        long start = System.nanoTime();
        Row[] rows = new Row[built.size()];
        IntStream.range(0, built.size()).parallel().forEach(i -> {
            TowerOption o = built.get(i);
            List<WaveMetrics> metrics = new BattleSimulator(scenario, List.of(o)).evaluateWaves(waves);
            List<Integer> ppm = new ArrayList<>(waves.size());
            List<Double> prevented = new ArrayList<>(waves.size());
            List<Double> useful = new ArrayList<>(waves.size());
            for (WaveMetrics m : metrics) {
                ppm.add(toPpm(eff.of(m)));
                prevented.add(m.preventedFraction());
                useful.add(m.usefulFraction());
            }
            rows[i] = new Row(o.getId(), List.copyOf(ppm), List.copyOf(prevented), List.copyOf(useful));
        });
        long millis = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        return new WaveTable(SCHEMA, signature(scenario, waves, eff), BattleSimulator.VERSION,
                scenario.rules().version(), scenario.id(), eff.a(), waves, millis, built.size() * waves.size(),
                List.of(rows));
    }

    /** {@code round_half_up(PPM × e)} for e in [0, 1]. */
    public static int toPpm(double e) {
        return (int) Math.floor(PPM * e + 0.5);
    }

    /** Effectiveness (ppm) per wave for every option id. */
    public Map<String, Map<Integer, Integer>> byOption() {
        Map<String, Map<Integer, Integer>> out = new LinkedHashMap<>();
        for (Row r : rows) {
            Map<Integer, Integer> m = new LinkedHashMap<>();
            for (int k = 0; k < waves.size(); k++) {
                m.put(waves.get(k), r.effectivenessPpm().get(k));
            }
            out.put(r.optionId(), Map.copyOf(m));
        }
        return out;
    }

    /** Rough in-memory size of the values (ids excluded): per cell one int and two doubles. */
    public long approxBytes() {
        return (long) rows.size() * waves.size() * (4 + 8 + 8) + rows.size() * 48L;
    }
}
