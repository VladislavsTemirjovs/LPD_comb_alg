package lv.towerdefense.evaluation;

import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Sampling policy of S1, S3 and S6: every unique path cell (the spatial union of all routes, see
 * {@link GameMap#pathCells()}) is one sample at its cell centre. For each sample it also records where it occurs on
 * each route, because S3 needs the route's movement direction there. Built once per scenario.
 */
public final class PathSamples {

    /** Occurrence of a sample on one route: the route's cells and the index of the sample within them. */
    public record Occurrence(List<Position> routeCells, int index) {
    }

    private final List<Position> cells;
    private final List<List<Occurrence>> occurrences;

    private PathSamples(List<Position> cells, List<List<Occurrence>> occurrences) {
        this.cells = cells;
        this.occurrences = occurrences;
    }

    public static PathSamples of(GameMap map) {
        List<Position> cells = map.pathCells();
        Map<Position, Integer> indexOf = new HashMap<>();
        List<List<Occurrence>> occ = new ArrayList<>(cells.size());
        for (int i = 0; i < cells.size(); i++) {
            indexOf.put(cells.get(i), i);
            occ.add(new ArrayList<>());
        }
        for (Route r : map.routes()) {
            for (int i = 0; i < r.cells().size(); i++) {
                occ.get(indexOf.get(r.cells().get(i))).add(new Occurrence(r.cells(), i));
            }
        }
        return new PathSamples(List.copyOf(cells), occ.stream().map(List::copyOf).toList());
    }

    public List<Position> cells() {
        return cells;
    }

    /** Where sample {@code i} lies on each route that passes through it (at least one). */
    public List<Occurrence> occurrences(int i) {
        return occurrences.get(i);
    }
}
