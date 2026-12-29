package lv.towerdefense.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Non-negative integer weight per {@link Criterion}; a problem fact read by the soft score rules.
 * A criterion with weight 0 does not influence the score. A criterion that is not implemented yet
 * ({@link Criterion#isImplemented()} false: S8) must have weight 0; a positive weight is refused instead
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
 * Every single match (one tower, one route sample for S6, or the whole layout's weakest route for S2) is rewarded {@code round(multiplier_c × value)}, so the
 * score stays an exact integer and incremental; the rounding error is at most 0.5 per match.
 */
public final class EvaluationWeights {

    /** Soft points of a perfect normalised layout (Q = 1). */
    public static final long SCALE = 1_000_000L;

    /**
     * Version of the normalisation rule (B6v2), recorded with every result: {@code N1} = fixed per-instance bounds
     * U_c from {@link ScoreBounds} (computed from the option list before solving, never from solver output),
     * multiplier {@code SCALE·w_c/(Σw·U_c)}, one {@code Math.round} per match, a criterion with U_c = 0 contributes 0.
     * S8 may be negative, so {@code Q} can drop below 0; it stays ≤ 1 only up to rounding and the non-reachable
     * bounds.
     */
    public static final String NORMALIZATION_VERSION = "N1";

    /** {@link #weightsVersion()} of the presets defined in code (EQUAL_*). */
    public static final String CODE_PRESETS = "code";

    public enum Mode { RAW, NORMALIZED }

    private final Map<Criterion, Integer> weights;
    private final Mode mode;
    private final ScoreBounds bounds;
    private final Map<Criterion, Double> multipliers;
    private final String name;
    private final String weightsVersion;

    private EvaluationWeights(Map<Criterion, Integer> weights, Mode mode, ScoreBounds bounds) {
        this(weights, mode, bounds, null, null);
    }

    private EvaluationWeights(Map<Criterion, Integer> weights, Mode mode, ScoreBounds bounds, String name,
                              String weightsVersion) {
        this.name = name;
        this.weightsVersion = weightsVersion;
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
     * <ul>
     *   <li>{@code EQUAL_IMPLEMENTED}: weight 1 on every implemented S1–S8 criterion (legacy excluded); grows with
     *       each step (B1 added S2, B3 S4/S5, B5 replaced S7 by savings, B8b added S8).</li>
     *   <li>{@code EQUAL_S1_S7}: frozen S1–S7 (S7 = savings) with weight 1 = EQUAL_IMPLEMENTED as of B5, so the B3–B5
     *       results stay reproducible after S8 joined.</li>
     *   <li>{@code EQUAL_R2}: frozen S1, S3, S6 and the legacy v1 S7 (cost efficiency) with weight 1 =
     *       EQUAL_IMPLEMENTED as of R2–SIM3b, so earlier results (e.g. EXP-10) stay reproducible.</li>
     * </ul>
     */
    public static Map<String, Map<Criterion, Integer>> presets() {
        Map<String, Map<Criterion, Integer>> p = new LinkedHashMap<>();
        Map<Criterion, Integer> equal = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) {
            if (c.isImplemented() && !c.isLegacy()) {
                equal.put(c, 1);
            }
        }
        p.put("EQUAL_IMPLEMENTED", equal);
        Map<Criterion, Integer> s17 = new EnumMap<>(Criterion.class);
        for (Criterion c : List.of(Criterion.S1_COVERAGE, Criterion.S2_WEAKEST_ROUTE, Criterion.S3_ANGLE,
                Criterion.S4_WAVE_25, Criterion.S5_WAVE_50, Criterion.S6_UNIQUE_COVERAGE, Criterion.S7_SAVINGS)) {
            s17.put(c, 1);
        }
        p.put("EQUAL_S1_S7", s17);
        Map<Criterion, Integer> r2 = new EnumMap<>(Criterion.class);
        for (Criterion c : List.of(Criterion.S1_COVERAGE, Criterion.S3_ANGLE, Criterion.S6_UNIQUE_COVERAGE,
                Criterion.LEGACY_COST_EFFICIENCY)) {
            r2.put(c, 1);
        }
        p.put("EQUAL_R2", r2);
        return Collections.unmodifiableMap(p);
    }

    /**
     * A named normalised weight set: a code preset ({@link #presets()}) or a versioned profile of
     * {@link WeightProfiles} (PROFILE_S1_S3 … PROFILE_S1_S8 of weights w1, PROFILE_REG of w2).
     *
     * @throws IllegalArgumentException for an unknown name
     */
    public static EvaluationWeights preset(String name) {
        Map<Criterion, Integer> w = presets().get(name);
        if (w != null) {
            return new EvaluationWeights(w, Mode.NORMALIZED, null, name, CODE_PRESETS);
        }
        WeightProfiles profiles = WeightProfiles.get();
        w = profiles.profiles().get(name);
        if (w != null) {
            return new EvaluationWeights(w, Mode.NORMALIZED, null, name, profiles.versionOf(name));
        }
        throw new IllegalArgumentException("unknown weight preset '" + name + "', known: " + presetNames());
    }

    /** All names {@link #preset} accepts: code presets, then the profiles of the weights file. */
    public static List<String> presetNames() {
        List<String> names = new java.util.ArrayList<>(presets().keySet());
        names.addAll(WeightProfiles.get().profiles().keySet());
        return List.copyOf(names);
    }

    /** Same weights with the instance bounds attached (only meaningful for NORMALIZED; RAW ignores bounds). */
    public EvaluationWeights withBounds(ScoreBounds bounds) {
        return new EvaluationWeights(weights, mode, bounds, name, weightsVersion);
    }

    /** Preset or profile name; {@code null} for ad-hoc weights ({@link #of}, {@link #only}, {@link #normalized}). */
    public String name() {
        return name;
    }

    /** {@link #CODE_PRESETS}, the weights file version of a profile, or {@code null} for ad-hoc weights. */
    public String weightsVersion() {
        return weightsVersion;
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
        return (name == null ? "" : name + "@" + weightsVersion + " ") + mode + " " + weights;
    }
}
