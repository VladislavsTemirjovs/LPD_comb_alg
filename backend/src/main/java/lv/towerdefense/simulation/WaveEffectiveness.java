package lv.towerdefense.simulation;

/**
 * Composite wave effectiveness {@code E_w = a · preventedDamage_w + (1 − a) · usefulDamage_w} (EVALUATION_MODEL §4).
 * {@code a} is a calibration parameter (D3), not a claimed optimum; it belongs to the evaluation-cache signature.
 */
public record WaveEffectiveness(double a) {

    /** Starting value approved in Q-R1-9 (survival first, decision 11); to be calibrated in D3. */
    public static final WaveEffectiveness INITIAL = new WaveEffectiveness(0.7);

    public WaveEffectiveness {
        if (!(a >= 0 && a <= 1)) {
            throw new IllegalArgumentException("a must be in [0, 1], was " + a);
        }
    }

    public double of(WaveMetrics m) {
        return a * m.preventedFraction() + (1 - a) * m.usefulFraction();
    }
}
