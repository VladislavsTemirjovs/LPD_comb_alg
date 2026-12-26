package lv.towerdefense.domain;

import java.util.List;

/**
 * Complete problem input as stored in a scenario JSON file.
 *
 * @param budget    maximum total price of all built towers
 * @param maxTowers maximum number of built towers
 */
public record Scenario(String id, String name, GameMap map, List<TowerType> towerTypes, int budget, int maxTowers) {
}
