package lv.towerdefense.simulation;

/** Damage formulas (R1 §3, §6). */
final class Combat {

    static final double EPS = 1e-9;

    private Combat() {
    }

    /** Physical damage after armor: {@code raw × (1 − armor)}. Magic damage ignores armor (armor 0). */
    static double afterArmor(double raw, double armor) {
        return raw * (1.0 - armor);
    }

    /** Cannon splash at distance {@code d} from the impact: {@code D × max(minFraction, 1 − falloff × d / R)}. */
    static double splash(double damage, double d, double radius, double minFraction, double falloff) {
        return damage * Math.max(minFraction, 1.0 - falloff * d / radius);
    }

    static boolean inRange(double cx, double cy, double range, double x, double y) {
        double dx = x - cx;
        double dy = y - cy;
        return dx * dx + dy * dy <= range * range + EPS;
    }
}
