package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefenseLimits;
import lv.towerdefense.domain.EvaluationWeights;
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
 * Soft rules (maximised). Each match is rewarded {@link EvaluationWeights#points} of its raw value (raw mode:
 * weight × value; normalised mode: scaled by the fixed instance bound, see {@code ScoreBounds}); a rule with weight 0
 * is skipped. All values are precomputed per option, so the rules only read numbers.
 * <ul>
 *   <li>S1 {@value #ROUTE_COVERAGE}: sum over active towers of the number of path cells (union of all routes) each
 *       tower covers on its own. Overlap between towers is counted for each tower; redundancy is S6's job.</li>
 *   <li>S3 {@value #ATTACK_ANGLE}: sum over active towers of their attack angle score.</li>
 *   <li>S6 {@value #UNIQUE_COVERAGE}: one reward per distinct path cell covered by at least one active tower;
 *       a sample covered by several towers counts once, so overlapping towers gain nothing.</li>
 *   <li>S7 {@value #COST_EFFICIENCY}: sum over active towers of their precomputed relative cost efficiency.</li>
 * </ul>
 * S2 (weakest route, B1), S4/S5 (wave 25/50 simulation, B3) and S8 (pair synergy, B8b) have no rule yet:
 * {@link EvaluationWeights} refuses a positive weight on them until their step is implemented.
 * H3 (tower count) and "only buildable cells" are not score rules: they hold by construction of the planning model
 * (see {@link DefensePlanFactory}).
 */
public class DefenseConstraintProvider implements ConstraintProvider {

    public static final String TOWER_COLLISION = "Tower collision";
    public static final String BUDGET_OVERFLOW = "Budget overflow";
    public static final String ROUTE_COVERAGE = "Route coverage (S1)";
    public static final String ATTACK_ANGLE = "Attack angle (S3)";
    public static final String UNIQUE_COVERAGE = "Unique route coverage (S6)";
    public static final String COST_EFFICIENCY = "Cost efficiency (S7)";

    @Override
    public Constraint[] defineConstraints(ConstraintFactory factory) {
        return new Constraint[]{
                towerCollision(factory),
                budgetOverflow(factory),
                routeCoverage(factory),
                attackAngle(factory),
                uniqueCoverage(factory),
                costEfficiency(factory)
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
        return perTower(factory, Criterion.S1_COVERAGE, ROUTE_COVERAGE);
    }

    Constraint attackAngle(ConstraintFactory factory) {
        return perTower(factory, Criterion.S3_ANGLE, ATTACK_ANGLE);
    }

    Constraint costEfficiency(ConstraintFactory factory) {
        return perTower(factory, Criterion.S7_COST_EFFICIENCY, COST_EFFICIENCY);
    }

    /**
     * Per-tower criterion: each active tower is rewarded {@code weights.points(c, rawValue)} (raw: weight × value;
     * normalised: round(SCALE × w_c / Σw × value / U_c)). Skipped entirely when the weight is 0.
     */
    private static Constraint perTower(ConstraintFactory factory, Criterion c, String name) {
        return factory.forEach(TowerPlacement.class)
                .filter(TowerPlacement::isActive)
                .join(EvaluationWeights.class)
                .filter((p, w) -> w.weight(c) > 0)
                .reward(HardSoftScore.ONE_SOFT, (p, w) -> w.points(c, p.getOption().rawValue(c)))
                .asConstraint(name);
    }

    /**
     * S6: (weights, active tower) -> (weights, covered sample index) -> distinct. Each remaining tuple is one path
     * cell covered at least once, rewarded {@code weights.points(S6, 1)}. Incremental: changing one tower only
     * adds/removes its own samples' tuples.
     */
    Constraint uniqueCoverage(ConstraintFactory factory) {
        return factory.forEach(EvaluationWeights.class)
                .filter(w -> w.weight(Criterion.S6_UNIQUE_COVERAGE) > 0)
                .join(factory.forEach(TowerPlacement.class).filter(TowerPlacement::isActive))
                .flattenLast(p -> p.getOption().getCoveredSamples())
                .distinct()
                .reward(HardSoftScore.ONE_SOFT, (w, sample) -> w.points(Criterion.S6_UNIQUE_COVERAGE, 1))
                .asConstraint(UNIQUE_COVERAGE);
    }
}
