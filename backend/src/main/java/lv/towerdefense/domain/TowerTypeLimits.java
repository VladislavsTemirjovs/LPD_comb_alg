package lv.towerdefense.domain;

import java.util.Map;
import java.util.TreeMap;

/**
 * U1 — the user's choice of tower types (problem fact, H4): tower type id → the most towers of that type that may be
 * built. A type without an entry is unlimited (still bounded by maxTowers and the budget); 0 means "do not use this
 * type". Without limits ({@link #NONE}) the score is exactly the score without this rule.
 */
public record TowerTypeLimits(Map<String, Integer> maxByType) {

    public static final TowerTypeLimits NONE = new TowerTypeLimits(Map.of());

    public TowerTypeLimits {
        maxByType = Map.copyOf(new TreeMap<>(maxByType == null ? Map.of() : maxByType));
        maxByType.forEach((type, max) -> {
            if (max == null || max < 0) {
                throw new IllegalArgumentException("towerLimits." + type + " must be >= 0, was " + max);
            }
        });
    }

    /**
     * Validated limits of a request: every key must be a tower type of the scenario.
     *
     * @param limits {@code null} or empty = no limits
     */
    public static TowerTypeLimits of(Map<String, Integer> limits, java.util.Collection<TowerType> types) {
        if (limits == null || limits.isEmpty()) {
            return NONE;
        }
        java.util.Set<String> known = new java.util.TreeSet<>();
        types.forEach(t -> known.add(t.id()));
        for (String type : limits.keySet()) {
            if (!known.contains(type)) {
                throw new IllegalArgumentException("towerLimits: unknown tower type '" + type + "', known: " + known);
            }
        }
        return new TowerTypeLimits(limits);
    }

    /** The limit of {@code type}, or {@link Integer#MAX_VALUE} if it has none. */
    public int maxOf(String type) {
        return maxByType.getOrDefault(type, Integer.MAX_VALUE);
    }

    public boolean isEmpty() {
        return maxByType.isEmpty();
    }

    /** Number of towers above the limits in a layout (0 = the layout respects every limit). */
    public int excess(java.util.List<TowerOption> layout) {
        Map<String, Integer> count = new TreeMap<>();
        layout.forEach(o -> count.merge(o.getType().id(), 1, Integer::sum));
        int out = 0;
        for (var e : count.entrySet()) {
            out += Math.max(0, e.getValue() - maxOf(e.getKey()));
        }
        return out;
    }
}
