package lv.towerdefense.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Non-negative integer weight per {@link Criterion}; a problem fact read by the soft score rules.
 * A criterion with weight 0 does not influence the score. A criterion that is not implemented yet
 * ({@link Criterion#isImplemented()} false: S2, S4, S5, S8) must have weight 0; a positive weight is refused instead
 * of silently scoring 0.
 * <p>
 * Two scales:
 * <ul>
 *   <li><b>RAW</b> ({@link #only}, {@link #of}): reward = {@code w_c × raw value}. Used for single-criterion runs,
 *       where raw values are readable and the ranking is the same as normalised.</li>
 *   <li><b>NORMALIZED</b> ({@link #normalized}, {@link #preset}): reward = {@code SCALE × w_c / Σw × value / U_c}
 *       with fixed instance bounds {@code U_c} ({@link ScoreBounds}), so
 *       {@code soft ≈ SCALE × Q}, {@code Q = Σ (w_c/Σw) × S_c/U_c ∈ [0, 1]}. Bounds are attached by the plan
 *       factory ({@link #withBounds}) before solving.</li>
 * </ul>
 * Every single match (one tower, or one route sample for S6) is rewarded {@code round(multiplier_c × value)}, so the
 * score stays an exact integer and incremental; the rounding error is at most 0.5 per match.
 */
public final class EvaluationWeights {

    /** Soft points of a perfect normalised layout (Q = 1). */
    public static final long SCALE = 1_000_000L;

    public enum Mode { RAW, NORMALIZED }

    private final Map<Criterion, Integer> weights;
    private final Mode mode;
    private final ScoreBounds bounds;
    private final Map<Criterion, Double> multipliers;

    private EvaluationWeights(Map<Criterion, Integer> weights, Mode mode, ScoreBounds bounds) {
        EnumMap<Criterion, Integer> copy = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            int w = weights.getOrDefault(c, 0);
            if (w < 0) {
                throw new IllegalArgumentException("weight of " + c + " must be >= 0, was " + w);
            }
            if (w > 0 && !c.isImplemented()) {
                throw new IllegalArgumentException(c + " is not implemented yet (planned in step " + c.plannedStep()
                        + "); its weight must be 0");
            }
            copy.put(c, w);
        }
        int total = copy.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) {
            throw new IllegalArgumentException("at least one criterion weight must be > 0");
        }
        this.weights = Collections.unmodifiableMap(copy);
        this.mode = mode;
        this.bounds = bounds;
        EnumMap<Criterion, Double> m = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            int w = copy.get(c);
            if (mode == Mode.RAW) {
                m.put(c, (double) w);
            } else if (bounds != null) {
                long u = bounds.of(c);
                m.put(c, u == 0 ? 0.0 : (double) SCALE * w / ((double) total * u));
            }
        }
        this.multipliers = Collections.unmodifiableMap(m);
    }

    public static EvaluationWeights of(Map<Criterion, Integer> weights) {
        return new EvaluationWeights(weights, Mode.RAW, null);
    }

    /** Only {@code criterion} counts (weight 1, raw values), every other weight is 0. */
    public static EvaluationWeights only(Criterion criterion) {
        return new EvaluationWeights(Map.of(criterion, 1), Mode.RAW, null);
    }

    /** Normalised weighted combination; bounds are attached later by the plan factory. */
    public static EvaluationWeights normalized(Map<Criterion, Integer> weights) {
        return new EvaluationWeights(weights, Mode.NORMALIZED, null);
    }

    /**
     * Named weight presets (all normalised). Only criteria implemented so far may carry weight; calibrated presets
     * (CAL) and the ablation profiles S1–S3 … S1–S8 come later, once their criteria exist.
     */
    public static Map<String, Map<Criterion, Integer>> presets() {
        Map<String, Map<Criterion, Integer>> p = new LinkedHashMap<>();
        Map<Criterion, Integer> equal = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            if (c.isImplemented()) {
                equal.put(c, 1);
            }
        }
        p.put("EQUAL_IMPLEMENTED", equal);
        return Collections.unmodifiableMap(p);
    }

    /** @throws IllegalArgumentException for an unknown preset name */
    public static EvaluationWeights preset(String name) {
        Map<Criterion, Integer> w = presets().get(name);
        if (w == null) {
            throw new IllegalArgumentException("unknown weight preset '" + name + "', known: " + presets().keySet());
        }
        return normalized(w);
    }

    /** Same weights with the instance bounds attached (only meaningful for NORMALIZED; RAW ignores bounds). */
    public EvaluationWeights withBounds(ScoreBounds bounds) {
        return new EvaluationWeights(weights, mode, bounds);
    }

    public int weight(Criterion criterion) {
        return weights.get(criterion);
    }

    public int totalWeight() {
        return weights.values().stream().mapToInt(Integer::intValue).sum();
    }

    public Mode mode() {
        return mode;
    }

    public ScoreBounds bounds() {
        return bounds;
    }

    /**
     * Soft points for one match with the raw value {@code value} of criterion {@code c}:
     * {@code round(multiplier_c × value)}.
     *
     * @throws IllegalStateException if NORMALIZED weights have no bounds yet
     */
    public long points(Criterion c, long value) {
        Double m = multipliers.get(c);
        if (m == null) {
            throw new IllegalStateException("normalised weights need bounds (EvaluationWeights.withBounds)");
        }
        return Math.round(m * value);
    }

    public Map<Criterion, Integer> asMap() {
        return weights;
    }

    @Override
    public String toString() {
        return mode + " " + weights;
    }
}
