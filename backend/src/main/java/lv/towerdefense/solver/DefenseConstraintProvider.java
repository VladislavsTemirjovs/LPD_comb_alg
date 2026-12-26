package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;
import lv.towerdefense.domain.DefenseLimits;
import lv.towerdefense.domain.TowerPlacement;

/**
 * Score rules.
 * <p>
 * Hard score unit = 1 currency unit, so both hard rules measure the size of a violation in the same unit.
 * <ul>
 *   <li>H1 {@value #TOWER_COLLISION}: for every pair of active slots on the same cell, penalty = price of the cheaper
 *       of the two towers (the money spent on a tower that cannot physically exist).</li>
 *   <li>H2 {@value #BUDGET_OVERFLOW}: penalty = {@code max(0, totalPrice - budget)}; spending exactly the budget is
 *       feasible.</li>
 * </ul>
 * Soft rules (maximised):
 * <ul>
 *   <li>S1 {@value #ROUTE_COVERAGE}: reward = sum over active towers of the precomputed number of route samples each
 *       tower covers on its own. Overlap between towers is counted for each tower; redundancy is S6's job.</li>
 * </ul>
 * H3 (tower count) and "only buildable cells" are not score rules: they hold by construction of the planning model
 * (see {@link DefensePlanFactory}).
 */
public class DefenseConstraintProvider implements ConstraintProvider {

    public static final String TOWER_COLLISION = "Tower collision";
    public static final String BUDGET_OVERFLOW = "Budget overflow";
    public static final String ROUTE_COVERAGE = "Route coverage (S1)";

    @Override
    public Constraint[] defineConstraints(ConstraintFactory factory) {
        return new Constraint[]{
                towerCollision(factory),
                budgetOverflow(factory),
                routeCoverage(factory)
        };
    }

    Constraint towerCollision(ConstraintFactory factory) {
        return factory.forEachUniquePair(TowerPlacement.class, Joiners.equal(TowerPlacement::getCellId))
                .filter((a, b) -> a.isActive() && b.isActive())
                .penalize(HardSoftScore.ONE_HARD, (a, b) -> Math.min(a.getPrice(), b.getPrice()))
                .asConstraint(TOWER_COLLISION);
    }

    Constraint budgetOverflow(ConstraintFactory factory) {
        return factory.forEach(TowerPlacement.class)
                .filter(TowerPlacement::isActive)
                .groupBy(ConstraintCollectors.sum(TowerPlacement::getPrice))
                .join(DefenseLimits.class)
                .filter((spent, limits) -> spent > limits.budget())
                .penalize(HardSoftScore.ONE_HARD, (spent, limits) -> spent - limits.budget())
                .asConstraint(BUDGET_OVERFLOW);
    }

    Constraint routeCoverage(ConstraintFactory factory) {
        return factory.forEach(TowerPlacement.class)
                .filter(TowerPlacement::isActive)
                .reward(HardSoftScore.ONE_SOFT, p -> p.getOption().getRouteCoverage())
                .asConstraint(ROUTE_COVERAGE);
    }
}
