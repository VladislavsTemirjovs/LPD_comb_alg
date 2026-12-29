package lv.towerdefense.solver;

import ai.timefold.solver.core.config.heuristic.selector.move.MoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.composite.UnionMoveSelectorConfig;
import ai.timefold.solver.core.config.heuristic.selector.move.factory.MoveIteratorFactoryConfig;
import ai.timefold.solver.core.config.localsearch.LocalSearchPhaseConfig;
import ai.timefold.solver.core.config.solver.SolverConfig;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * P1-N1 / P1-N2 — local search neighbourhood variants for controlled comparisons (benchmark only; the web service
 * uses {@link #FULL}, i.e. {@code solverConfig.xml} unchanged).
 * <ul>
 *   <li>{@link #FULL} — change, double change, SynergyMove (the XML).</li>
 *   <li>{@link #NO_SYNERGY} — change, double change: the A/B baseline for SynergyMove (P1-N2).</li>
 *   <li>{@link #NEARBY} — FULL + {@link NearbyMove} (P1-N1).</li>
 *   <li>{@link #CHANGE_ONLY} — single change moves only: shows what the double change move adds.</li>
 * </ul>
 */
public enum Neighborhood {
    FULL, NO_SYNERGY, NEARBY, CHANGE_ONLY;

    /** Case-insensitive name; {@code null} or blank = {@link #FULL}. */
    public static Neighborhood parse(String name) {
        return name == null || name.isBlank() ? FULL : valueOf(name.trim().toUpperCase(Locale.ROOT));
    }

    /** Applies this neighbourhood to the local search phase of {@code config} (in place) and returns it. */
    public SolverConfig apply(SolverConfig config) {
        if (this == FULL) {
            return config;
        }
        for (var phase : config.getPhaseConfigList()) {
            if (!(phase instanceof LocalSearchPhaseConfig ls)) {
                continue;
            }
            UnionMoveSelectorConfig union = (UnionMoveSelectorConfig) ls.getMoveSelectorConfig();
            List<MoveSelectorConfig> children = new ArrayList<>(union.getMoveSelectorList());
            switch (this) {
                case NO_SYNERGY -> children.removeIf(Neighborhood::isSynergy);
                case CHANGE_ONLY -> children = new ArrayList<>(children.subList(0, 1));
                case NEARBY -> children.add(new MoveIteratorFactoryConfig()
                        .withMoveIteratorFactoryClass(NearbyMoveFactory.class)
                        .withMoveIteratorFactoryCustomProperties(
                                Map.of("radius", Integer.toString(NearbyMoveFactory.DEFAULT_RADIUS))));
                default -> throw new IllegalStateException();
            }
            union.setMoveSelectorList(children);
        }
        return config;
    }

    private static boolean isSynergy(MoveSelectorConfig c) {
        return c instanceof MoveIteratorFactoryConfig f && f.getMoveIteratorFactoryClass() == SynergyMoveFactory.class;
    }
}
