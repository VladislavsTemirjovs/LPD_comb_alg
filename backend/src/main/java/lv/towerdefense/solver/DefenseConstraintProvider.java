package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.Constraint;
import ai.timefold.solver.core.api.score.stream.ConstraintCollectors;
import ai.timefold.solver.core.api.score.stream.ConstraintFactory;
import ai.timefold.solver.core.api.score.stream.ConstraintProvider;
import ai.timefold.solver.core.api.score.stream.Joiners;
import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefenseLimits;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.RouteSample;
import lv.towerdefense.domain.RouteSamples;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerTypeLimits;

/**
 * Score rules.
 * <p>
 * Hard score unit = 1 currency unit, so both hard rules measure the size of a violation in the same unit.
 * <ul>
 *   <li>H1 {@value #TOWER_COLLISION}: for every pair of active slots on the same cell, penalty = price of the cheaper
 *       of the two towers (the money spent on a tower that cannot physically exist).</li>
 *   <li>H2 {@value #BUDGET_OVERFLOW}: penalty = {@code max(0, totalPrice - budget)}; spending exactly the budget is
 *       feasible.</li>
 *   <li>H4 {@value #TOWER_TYPE_LIMIT} (U1, the user's choice of tower types): for every tower type built more often
 *       than its limit, penalty = (count − limit) × price of the type (the money spent on towers that are not
 *       allowed). A limit of 0 forbids the type; without limits the rule has no matches.</li>
 * </ul>
 * Soft rules (maximised). Each match is rewarded {@link EvaluationWeights#points} of its raw value (raw mode:
 * weight × value; normalised mode: scaled by the fixed instance bound, see {@code ScoreBounds}); a rule with weight 0
 * is skipped. All values are precomputed per option, so the rules only read numbers.
 * <ul>
 *   <li>S1 {@value #ROUTE_COVERAGE}: sum over active towers of the number of path cells (union of all routes) each
 *       tower covers on its own. Overlap between towers is counted for each tower; redundancy is S6's job.</li>
 *   <li>S2 {@value #WEAKEST_ROUTE}: one reward for the whole layout, {@code points(S2, min_r ppm(|C_r(T)|))}: the
 *       coverage share (ppm) of the worst-covered route, where {@code C_r(T)} are the distinct cells of route r covered
 *       by at least one active tower. A cell shared by two routes counts in both. Single route: S2 = S6 / |P|.</li>
 *   <li>S3 {@value #ATTACK_ANGLE}: sum over active towers of their attack angle score.</li>
 *   <li>S4 {@value #WAVE_25} / S5 {@value #WAVE_50}: sum over active towers of the precomputed single-tower
 *       effectiveness {@code E_25({t})} / {@code E_50({t})} (ppm) from the immutable wave table; no battle runs during
 *       a move.</li>
 *   <li>S6 {@value #UNIQUE_COVERAGE}: one reward per distinct path cell covered by at least one active tower;
 *       a sample covered by several towers counts once, so overlapping towers gain nothing.</li>
 *   <li>S7 {@value #SAVINGS}: one reward for the layout, {@code points(S7, savingsPpm(spent, budget))}; the empty
 *       layout gets the full bonus, an overspent one 0. Its weight must stay small (decision 47).</li>
 *   <li>Legacy v1 S7 {@value #COST_EFFICIENCY}: sum over active towers of their relative cost efficiency (only for
 *       the frozen EQUAL_R2 preset).</li>
 * </ul>
 * <ul>
 *   <li>S8 {@value #SYNERGY}: for every unordered pair of active towers, {@code points(S8, s8(i,j))} with the
 *       precomputed pair value from the pair table (may be negative, so {@code impact}, not {@code reward}); pairs
 *       outside the table (and same-cell pairs, which are infeasible anyway) are 0 and produce no match.</li>
 * </ul>
 * H3 (tower count) and "only buildable cells" are not score rules: they hold by construction of the planning model
 * (see {@link DefensePlanFactory}).
 */
public class DefenseConstraintProvider implements ConstraintProvider {

    public static final String TOWER_COLLISION = "Tower collision";
    public static final String BUDGET_OVERFLOW = "Budget overflow";
    public static final String TOWER_TYPE_LIMIT = "Tower type limit";
    public static final String ROUTE_COVERAGE = "Route coverage (S1)";
    public static final String WEAKEST_ROUTE = "Weakest route coverage (S2)";
    public static final String ATTACK_ANGLE = "Attack angle (S3)";
    public static final String WAVE_25 = "Wave 25 effectiveness (S4)";
    public static final String WAVE_50 = "Wave 50 effectiveness (S5)";
    public static final String UNIQUE_COVERAGE = "Unique route coverage (S6)";
    public static final String COST_EFFICIENCY = "Legacy cost efficiency (v1 S7)";
    public static final String SAVINGS = "Savings (S7)";
    public static final String SYNERGY = "Pair synergy (S8)";

    @Override
    public Constraint[] defineConstraints(ConstraintFactory factory) {
        return new Constraint[]{
                towerCollision(factory),
                budgetOverflow(factory),
                towerTypeLimit(factory),
                routeCoverage(factory),
                weakestRoute(factory),
                attackAngle(factory),
                wave25(factory),
                wave50(factory),
                uniqueCoverage(factory),
                costEfficiency(factory),
                savings(factory),
                synergy(factory)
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

    Constraint towerTypeLimit(ConstraintFactory factory) {
        return factory.forEach(TowerPlacement.class)
                .filter(TowerPlacement::isActive)
                .groupBy(p -> p.getOption().getType().id(), ConstraintCollectors.count(),
                        ConstraintCollectors.sum(TowerPlacement::getPrice))
                .join(TowerTypeLimits.class)
                .filter((type, count, price, limits) -> count > limits.maxOf(type))
                .penalize(HardSoftScore.ONE_HARD,
                        (type, count, price, limits) -> (count - limits.maxOf(type)) * (price / count))
                .asConstraint(TOWER_TYPE_LIMIT);
    }

    Constraint routeCoverage(ConstraintFactory factory) {
        return perTower(factory, Criterion.S1_COVERAGE, ROUTE_COVERAGE);
    }

    /**
     * S2: active tower -> its covered (route, cell) samples -> distinct -> count per route; {@code complement} adds
     * every route nobody covers with count 0; the minimum share over all routes is rewarded once. Incremental: a move
     * changes only the counts of the routes the changed towers touch.
     */
    Constraint weakestRoute(ConstraintFactory factory) {
        return factory.forEach(TowerPlacement.class)
                .filter(TowerPlacement::isActive)
                .flattenLast(p -> p.getOption().getCoveredRouteSamples())
                .distinct()
                .groupBy(RouteSample::route, ConstraintCollectors.count())
                .complement(RouteSamples.class, r -> 0L)
                .groupBy(ConstraintCollectors.min((RouteSamples r, Long covered) -> r.ppm(covered.intValue())))
                .join(EvaluationWeights.class)
                .filter((ppm, w) -> w.weight(Criterion.S2_WEAKEST_ROUTE) > 0)
                .reward(HardSoftScore.ONE_SOFT, (ppm, w) -> w.points(Criterion.S2_WEAKEST_ROUTE, ppm))
                .asConstraint(WEAKEST_ROUTE);
    }

    Constraint attackAngle(ConstraintFactory factory) {
        return perTower(factory, Criterion.S3_ANGLE, ATTACK_ANGLE);
    }

    Constraint wave25(ConstraintFactory factory) {
        return perTower(factory, Criterion.S4_WAVE_25, WAVE_25);
    }

    Constraint wave50(ConstraintFactory factory) {
        return perTower(factory, Criterion.S5_WAVE_50, WAVE_50);
    }

    Constraint costEfficiency(ConstraintFactory factory) {
        return perTower(factory, Criterion.LEGACY_COST_EFFICIENCY, COST_EFFICIENCY);
    }

    /**
     * S7: all slots (also unassigned and EMPTY, price 0) -> total price -> one reward per layout. Starting from every
     * slot, not only active towers, makes the empty layout produce a match too.
     */
    Constraint savings(ConstraintFactory factory) {
        return factory.forEachIncludingUnassigned(TowerPlacement.class)
                .groupBy(ConstraintCollectors.sum(TowerPlacement::getPrice))
                .join(DefenseLimits.class)
                .join(EvaluationWeights.class)
                .filter((spent, limits, w) -> w.weight(Criterion.S7_SAVINGS) > 0)
                .reward(HardSoftScore.ONE_SOFT, (spent, limits, w) -> w.points(Criterion.S7_SAVINGS,
                        DefensePlan.savingsPpm(spent.intValue(), limits.budget())))
                .asConstraint(SAVINGS);
    }

    /** S8: unique pairs of active slots, value read from the first option's partner map (symmetric). */
    Constraint synergy(ConstraintFactory factory) {
        return factory.forEachUniquePair(TowerPlacement.class)
                .filter((a, b) -> a.isActive() && b.isActive())
                .join(EvaluationWeights.class)
                .filter((a, b, w) -> w.weight(Criterion.S8_SYNERGY) > 0
                        && a.getOption().pairSynergyPpm(b.getOption()) != 0)
                .impact(HardSoftScore.ONE_SOFT,
                        (a, b, w) -> w.points(Criterion.S8_SYNERGY, a.getOption().pairSynergyPpm(b.getOption())))
                .asConstraint(SYNERGY);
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
