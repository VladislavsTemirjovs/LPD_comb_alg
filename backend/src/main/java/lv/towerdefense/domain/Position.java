package lv.towerdefense.domain;

/**
 * Integer grid coordinate. {@code x} grows to the right (column), {@code y} grows downwards (row).
 */
public record Position(int x, int y) {

    /** True if {@code other} shares an edge with this cell (4-neighbourhood, no diagonals). */
    public boolean isOrthogonallyAdjacentTo(Position other) {
        return Math.abs(x - other.x) + Math.abs(y - other.y) == 1;
    }

    public boolean isInside(int width, int height) {
        return x >= 0 && y >= 0 && x < width && y < height;
    }
}
