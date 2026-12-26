package lv.towerdefense.domain;

/**
 * Scenario limits as a single problem fact, so constraint streams can join against it.
 *
 * @param budget    maximum total price of all built towers (H2)
 * @param maxTowers maximum number of built towers (H3; guaranteed by the number of slots)
 */
public record DefenseLimits(int budget, int maxTowers) {
}
