package lv.towerdefense.evaluation;

import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteSample;
import lv.towerdefense.domain.RouteSamples;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Sampling policy of S1, S3 and S6: every unique path cell (the spatial union of all routes, see
 * {@link GameMap#pathCells()}) is one sample at its cell centre. For each sample it also records where it occurs on
 * each route, because S3 needs the route's movement direction there, and the per-route sample sets {@code P_r} of S2
 * (a route's distinct cells). Built once per scenario.
 */
public final class PathSamples {

    /** Occurrence of a sample on one route: the route's cells and the index of the sample within them. */
    public record Occurrence(List<Position> routeCells, int index) {
    }

    private final List<Position> cells;
    private final List<List<Occurrence>> occurrences;
    private final List<RouteSamples> routes;
    private final List<List<RouteSample>> routeSamplesOf;

    private PathSamples(List<Position> cells, List<List<Occurrence>> occurrences, List<RouteSamples> routes,
                        List<List<RouteSample>> routeSamplesOf) {
        this.cells = cells;
        this.occurrences = occurrences;
        this.routes = routes;
        this.routeSamplesOf = routeSamplesOf;
    }

    public static PathSamples of(GameMap map) {
        List<Position> cells = map.pathCells();
        Map<Position, Integer> indexOf = new HashMap<>();
        List<List<Occurrence>> occ = new ArrayList<>(cells.size());
        for (int i = 0; i < cells.size(); i++) {
            indexOf.put(cells.get(i), i);
            occ.add(new ArrayList<>());
        }
        List<RouteSamples> routes = new ArrayList<>(map.routes().size());
        List<List<RouteSample>> rs = new ArrayList<>(cells.size());
        for (int i = 0; i < cells.size(); i++) {
            rs.add(new ArrayList<>());
        }
        for (int ri = 0; ri < map.routes().size(); ri++) {
            Route r = map.routes().get(ri);
            for (int i = 0; i < r.cells().size(); i++) {
                occ.get(indexOf.get(r.cells().get(i))).add(new Occurrence(r.cells(), i));
            }
            LinkedHashSet<Position> distinct = new LinkedHashSet<>(r.cells());
            RouteSamples route = new RouteSamples(ri, r.id(), distinct.size());
            routes.add(route);
            for (Position p : distinct) {
                int s = indexOf.get(p);
                rs.get(s).add(new RouteSample(route, s));
            }
        }
        return new PathSamples(List.copyOf(cells), occ.stream().map(List::copyOf).toList(), List.copyOf(routes),
                rs.stream().map(List::copyOf).toList());
    }

    /** The sample sets {@code P_r} of all routes (S2), in route order. */
    public List<RouteSamples> routes() {
        return routes;
    }

    /**
     * The route samples of the given path cells: for each cell, one {@link RouteSample} per route through it (a
     * route that visits the cell twice still gives one). Used to precompute an option's S2 contribution.
     */
    public List<RouteSample> routeSamples(List<Integer> sampleIndices) {
        List<RouteSample> out = new ArrayList<>();
        for (int s : sampleIndices) {
            out.addAll(routeSamplesOf.get(s));
        }
        return List.copyOf(out);
    }

    public List<Position> cells() {
        return cells;
    }

    /** Where sample {@code i} lies on each route that passes through it (at least one). */
    public List<Occurrence> occurrences(int i) {
        return occurrences.get(i);
    }
}
