package lv.towerdefense.domain;

/**
 * The sample set {@code P_r} of one route for S2 (problem fact): the route's distinct cells, so a cell the route
 * visits twice counts once. A cell shared with another route belongs to both routes' sample sets.
 *
 * @param index   position of the route in {@link GameMap#routes()}
 * @param routeId the route's id
 * @param size    {@code |P_r|}, the number of distinct cells of the route (validated scenarios have no empty route)
 */
public record RouteSamples(int index, String routeId, int size) {

    /** Fixed-point unit of S2: a fully covered route scores {@value} (parts per million). */
    public static final int PPM = 1_000_000;

    public RouteSamples {
        if (size <= 0) {
            throw new IllegalArgumentException("route " + routeId + " has no cells");
        }
    }

    /**
     * Coverage share {@code covered / size} in parts per million, rounded half up. Monotone in {@code covered}, so the
     * minimum of the rounded shares is the rounded minimum share.
     */
    public int ppm(int covered) {
        if (covered < 0 || covered > size) {
            throw new IllegalArgumentException("covered " + covered + " outside 0.." + size + " for route " + routeId);
        }
        return (int) ((2L * PPM * covered + size) / (2L * size));
    }
}
