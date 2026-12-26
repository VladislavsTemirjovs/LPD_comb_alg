package lv.towerdefense.domain;

/**
 * A kind of tower that can be built.
 *
 * @param price build cost in game currency units
 * @param range attack radius measured in cells (Euclidean distance between cell centres)
 */
public record TowerType(String id, String name, int price, double range) {
}
