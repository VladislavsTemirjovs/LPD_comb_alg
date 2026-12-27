package lv.towerdefense.domain;

import java.util.Map;

/**
 * How enemies of a wave are assigned to routes (decision 15: deterministic, before the battle).
 *
 * @param shares for {@code SHARES}: route id to a positive relative share; ignored for {@code ROUND_ROBIN}
 */
public record RouteAssignment(Mode mode, Map<String, Integer> shares) {

    public static final RouteAssignment ROUND_ROBIN = new RouteAssignment(Mode.ROUND_ROBIN, null);

    public enum Mode {
        /** Enemy {@code j} takes route {@code j mod routeCount}. */
        ROUND_ROBIN,
        /** Enemies are spread over routes in proportion to {@code shares}. */
        SHARES
    }
}
