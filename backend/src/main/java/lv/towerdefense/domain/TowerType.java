package lv.towerdefense.domain;

/**
 * A kind of tower that can be built.
 *
 * @param price build cost in game currency units
 * @param range attack radius measured in cells (Euclidean distance between cell centres)
 * @param stats battle parameters from the rules catalog; {@code null} for test types without battle data
 */
public record TowerType(String id, String name, int price, double range, TowerStats stats) {

    /** Tower type without battle stats (geometry-only tests). */
    public TowerType(String id, String name, int price, double range) {
        this(id, name, price, range, null);
    }
}
