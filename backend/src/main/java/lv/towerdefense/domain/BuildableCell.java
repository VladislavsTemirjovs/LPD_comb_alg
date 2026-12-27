package lv.towerdefense.domain;

/**
 * A grid cell on which a tower may be built: every cell that is neither on a route nor an obstacle (see
 * {@link GameMap#derive}).
 */
public record BuildableCell(String id, int x, int y) {

    public Position position() {
        return new Position(x, y);
    }
}
