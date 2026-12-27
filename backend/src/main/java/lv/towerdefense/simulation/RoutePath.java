package lv.towerdefense.simulation;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;

import java.util.List;

/**
 * A route as a continuous path for movement: the polyline through its cell centres. Consecutive cells are
 * orthogonally adjacent, so every segment is 1 cell long and the path length is {@code cells - 1}. Distance 0 is the
 * entry cell, distance {@link #length()} the base.
 */
public final class RoutePath {

    private final String id;
    private final List<Position> cells;

    public RoutePath(Route route) {
        this.id = route.id();
        this.cells = List.copyOf(route.cells());
    }

    public String id() {
        return id;
    }

    public double length() {
        return cells.size() - 1;
    }

    /** Point at path distance {@code d}, clamped to [0, length]; {@code [x, y]} in cell-centre coordinates. */
    public double[] positionAt(double d) {
        int segments = cells.size() - 1;
        if (segments == 0 || d <= 0) {
            Position p = cells.getFirst();
            return new double[]{p.x(), p.y()};
        }
        if (d >= segments) {
            Position p = cells.getLast();
            return new double[]{p.x(), p.y()};
        }
        int k = (int) Math.floor(d);
        double f = d - k;
        Position a = cells.get(k);
        Position b = cells.get(k + 1);
        return new double[]{a.x() + f * (b.x() - a.x()), a.y() + f * (b.y() - a.y())};
    }
}
