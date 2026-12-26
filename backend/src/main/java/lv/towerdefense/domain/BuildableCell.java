package lv.towerdefense.domain;

/**
 * A grid cell on which a tower may be built. Only cells listed explicitly in the scenario are buildable.
 */
public record BuildableCell(String id, int x, int y) {

    public Position position() {
        return new Position(x, y);
    }
}
