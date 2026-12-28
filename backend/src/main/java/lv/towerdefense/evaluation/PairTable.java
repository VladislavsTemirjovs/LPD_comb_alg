package lv.towerdefense.evaluation;

import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.simulation.WaveEffectiveness;
import lv.towerdefense.simulation.WaveMetrics;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * B8a — sparse table of pairwise interactions for S8 (EVALUATION_MODEL §5). For a candidate pair (i, j) and each
 * representative wave w the simulator plays wave w alone with both towers built:
 * {@code I_w(i,j) = E_w({i,j}) − E_w({i}) − E_w({j}) + E_w(∅)}, with {@code E_w(∅) = 0} (no tower prevents or
 * damages anything). The pair value is {@code s8 = Σ_w β_w I_w(i,j)}; positive = complementary, negative =
 * diminishing return as measured by E (not "the pair is bad"). Pairs outside the table count as 0 — an approximation,
 * measured against the full pair set on XS.
 * <p>
 * Candidates (decision B8-1): distinct cells, together within budget, and
 * <ul>
 *   <li>{@link #OVERLAP}: their covered path cells intersect, or</li>
 *   <li>{@link #SEQUENTIAL}: both cover some route and, along that route, one tower's covered stretch starts at most
 *       {@code gapCells} cells after the other's ends; {@code gapCells = ceil(max Ice slow duration × max enemy speed)},
 *       the distance a slowed enemy can travel before the slow wears off.</li>
 * </ul>
 * With {@code full = true} every distinct-cell, within-budget pair is simulated (accuracy reference for small maps).
 */
public record PairTable(String schema, String signature, String waveSignature, boolean full, int gapCells,
                        List<Integer> waves, List<Double> beta, double a, long computeMillis, int simulations,
                        long allPairs, List<Pair> pairs) {

    public static final String SCHEMA = "td-pair-table/1";
    public static final int OVERLAP = 1;
    public static final int SEQUENTIAL = 2;

    /**
     * One simulated pair; {@code a < b} by option order.
     *
     * @param reasons        bit set of {@link #OVERLAP} / {@link #SEQUENTIAL} (0 only in a full table)
     * @param interactionPpm {@code round_half_up(10^6 · I_w)} per wave, aligned with {@link #waves}
     * @param s8Ppm          {@code round_half_up(10^6 · Σ β_w I_w)}
     */
    public record Pair(String a, String b, int reasons, List<Integer> interactionPpm, int s8Ppm) {
    }

    /** Equal β over the waves (decision B8-2: 0.25 each for 10/25/35/50). */
    public static List<Double> equalBeta(int n) {
        List<Double> b = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            b.add(1.0 / n);
        }
        return List.copyOf(b);
    }

    /** {@code ceil(max slowDuration over tower types × max enemy speed)}; 0 if no tower slows. */
    public static int gapCells(Scenario s) {
        double slow = 0;
        for (TowerType t : s.towerTypes()) {
            if (t.stats() != null && t.stats().slowDuration() != null) {
                slow = Math.max(slow, t.stats().slowDuration());
            }
        }
        double speed = s.rules().enemyTypes().stream().mapToDouble(EnemyType::speed).max().orElse(0);
        return (int) Math.ceil(slow * speed - 1e-9);
    }

    /**
     * The budget is part of the key because it selects the candidates (a pair must fit in the budget); the wave
     * signature does not contain it (single-tower values do not depend on the budget).
     */
    public static String signature(String waveSignature, boolean full, int gapCells, List<Double> beta, int budget) {
        String key = SCHEMA + "|" + waveSignature + "|" + (full ? "full" : "overlap+sequential") + "|" + gapCells + "|"
                + beta + "|budget=" + budget;
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Covered route positions (indices into the route's cell list) of a tower, per route. */
    static List<int[]> routeStretches(Scenario s, TowerOption o) {
        List<int[]> out = new ArrayList<>();
        for (Route r : s.map().routes()) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            List<Position> cells = r.cells();
            for (int i = 0; i < cells.size(); i++) {
                if (RouteCoverage.covers(o.getCell().position(), o.getType().range(), cells.get(i))) {
                    lo = Math.min(lo, i);
                    hi = Math.max(hi, i);
                }
            }
            out.add(lo == Integer.MAX_VALUE ? null : new int[]{lo, hi});
        }
        return out;
    }

    /** Reason bits of a pair (0 = not a candidate). */
    static int reasons(Set<Integer> coveredA, Set<Integer> coveredB, List<int[]> stretchA, List<int[]> stretchB,
                       int gapCells) {
        int r = 0;
        for (int s : coveredA) {
            if (coveredB.contains(s)) {
                r |= OVERLAP;
                break;
            }
        }
        for (int k = 0; k < stretchA.size(); k++) {
            int[] x = stretchA.get(k), y = stretchB.get(k);
            if (x == null || y == null) {
                continue;
            }
            int gap = Math.max(y[0] - x[1], x[0] - y[1]);   // > 0: disjoint stretches, cells between them + 1
            if (gap > 0 && gap <= gapCells + 1) {
                r |= SEQUENTIAL;
            }
        }
        return r;
    }

    public static PairTable compute(Scenario scenario, List<TowerOption> options, WaveTable waveTable,
                                    WaveEffectiveness eff, boolean full) {
        List<TowerOption> built = options.stream().filter(o -> !o.isEmpty()).toList();
        int n = built.size();
        int gap = gapCells(scenario);
        List<Integer> waves = waveTable.waves();
        List<Double> beta = equalBeta(waves.size());
        Map<String, Integer> rowOf = new HashMap<>();
        for (int i = 0; i < waveTable.rows().size(); i++) {
            rowOf.put(waveTable.rows().get(i).optionId(), i);
        }
        List<Set<Integer>> covered = new ArrayList<>(n);
        List<List<int[]>> stretch = new ArrayList<>(n);
        for (TowerOption o : built) {
            covered.add(new HashSet<>(o.getCoveredSamples()));
            stretch.add(routeStretches(scenario, o));
        }
        List<int[]> todo = new ArrayList<>();
        long all = 0;
        for (int i = 0; i < n; i++) {
            for (int j = i + 1; j < n; j++) {
                TowerOption x = built.get(i), y = built.get(j);
                if (x.getCell().id().equals(y.getCell().id()) || x.getPrice() + y.getPrice() > scenario.budget()) {
                    continue;
                }
                all++;
                int r = reasons(covered.get(i), covered.get(j), stretch.get(i), stretch.get(j), gap);
                if (full || r != 0) {
                    todo.add(new int[]{i, j, r});
                }
            }
        }
        long start = System.nanoTime();
        Pair[] out = new Pair[todo.size()];
        IntStream.range(0, todo.size()).parallel().forEach(k -> {
            int[] t = todo.get(k);
            TowerOption x = built.get(t[0]), y = built.get(t[1]);
            List<WaveMetrics> m = new BattleSimulator(scenario, List.of(x, y)).evaluateWaves(waves);
            WaveTable.Row rx = waveTable.rows().get(rowOf.get(x.getId()));
            WaveTable.Row ry = waveTable.rows().get(rowOf.get(y.getId()));
            List<Integer> ppm = new ArrayList<>(waves.size());
            double s8 = 0;
            for (int w = 0; w < waves.size(); w++) {
                double eij = eff.of(m.get(w));
                double ei = eff.a() * rx.prevented().get(w) + (1 - eff.a()) * rx.useful().get(w);
                double ej = eff.a() * ry.prevented().get(w) + (1 - eff.a()) * ry.useful().get(w);
                double interaction = eij - ei - ej;   // + E_w(∅) = 0
                ppm.add(roundPpm(interaction));
                s8 += beta.get(w) * interaction;
            }
            out[k] = new Pair(x.getId(), y.getId(), t[2], List.copyOf(ppm), roundPpm(s8));
        });
        long millis = Math.max(1, (System.nanoTime() - start) / 1_000_000);
        return new PairTable(SCHEMA, signature(waveTable.signature(), full, gap, beta, scenario.budget()), waveTable.signature(), full, gap,
                waves, beta, eff.a(), millis, todo.size() * waves.size(), all, List.of(out));
    }

    /** {@code round_half_up(10^6 · v)} for signed v. */
    public static int roundPpm(double v) {
        return (int) Math.floor(1_000_000 * v + 0.5);
    }

    /** Pair value lookup: key "a|b" with a < b in option order as stored. */
    public Map<String, Integer> s8ByKey() {
        Map<String, Integer> m = new HashMap<>(pairs.size() * 2);
        for (Pair p : pairs) {
            m.put(p.a() + "|" + p.b(), p.s8Ppm());
        }
        return m;
    }

    public long approxBytes() {
        return (long) pairs.size() * (waves.size() * 4L + 4 + 64);
    }
}
