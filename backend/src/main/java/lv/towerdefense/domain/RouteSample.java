package lv.towerdefense.domain;

/**
 * One element of a route's sample set {@code P_r} (S2): path cell {@code sample} (index into
 * {@link GameMap#pathCells()}) on route {@code route}. A cell shared by two routes gives two different elements, one per
 * route, so it counts in each route's coverage share.
 */
public record RouteSample(RouteSamples route, int sample) {
}
