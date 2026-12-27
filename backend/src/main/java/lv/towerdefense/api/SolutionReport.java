package lv.towerdefense.api;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.Arrays;
import java.util.List;

/**
 * JSON view of a solved {@link DefensePlan}: score, budget use and the built towers.
 *
 * @param score      Timefold score text, e.g. {@code "0hard/40soft"}
 * @param feasible   true if the hard score is 0
 * @param towers     built towers only (slots holding {@link TowerOption#EMPTY} are left out)
 */
public record SolutionReport(
        String scenarioId,
        String score,
        long hardScore,
        long softScore,
        boolean feasible,
        int totalPrice,
        int budget,
        long towerCount,
        int maxTowers,
        long precomputeMillis,
        int uniqueRouteCoverage,
        String weightMode,
        List<CriterionScore> criteria,
        List<Tower> towers) {

    /**
     * Explanation of one criterion's share of the soft score.
     *
     * @param raw        layout value S_c (sum over towers; distinct samples for S6)
     * @param bound      fixed instance upper bound U_c (normalised mode), else {@code null}
     * @param normalized {@code S_c / U_c} (normalised mode), else {@code null}
     * @param points     soft points from this criterion; the points of all criteria add up to {@code softScore}
     */
    public record CriterionScore(String criterion, int weight, long raw, Long bound, Double normalized, long points) {
    }

    /** One built tower with its precomputed raw criterion values (S1 path coverage, S3 angle, S7 cost efficiency). */
    public record Tower(String slotId, String optionId, String cellId, int x, int y,
                        String towerType, int price, double range, int routeCoverage,
                        int angleScore, int costEfficiency) {
    }

    public static SolutionReport from(DefensePlan plan) {
        List<Tower> towers = plan.getPlacements().stream()
                .filter(TowerPlacement::isActive)
                .map(SolutionReport::toTower)
                .toList();
        var score = plan.getScore();
        return new SolutionReport(
                plan.getScenarioId(),
                score == null ? null : score.toString(),
                score == null ? 0 : score.hardScore(),
                score == null ? 0 : score.softScore(),
                score != null && score.hardScore() == 0,
                plan.getTotalPrice(),
                plan.getBudget(),
                plan.getActiveTowerCount(),
                plan.getMaxTowers(),
                plan.getPrecomputeMillis(),
                plan.getUniqueRouteCoverage(),
                plan.getWeights().mode().name(),
                criteria(plan),
                towers);
    }

    private static List<CriterionScore> criteria(DefensePlan plan) {
        EvaluationWeights w = plan.getWeights();
        boolean normalized = w.mode() == EvaluationWeights.Mode.NORMALIZED && w.bounds() != null;
        return Arrays.stream(Criterion.values())
                .filter(c -> w.weight(c) > 0)
                .map(c -> {
                    long raw = plan.criterionRaw(c);
                    Long bound = normalized ? w.bounds().of(c) : null;
                    Double share = bound == null ? null : bound == 0 ? 0.0 : (double) raw / bound;
                    return new CriterionScore(c.name(), w.weight(c), raw, bound, share, plan.criterionPoints(c));
                })
                .toList();
    }

    private static Tower toTower(TowerPlacement p) {
        TowerOption o = p.getOption();
        return new Tower(p.getId(), o.getId(), o.getCell().id(), o.getCell().x(), o.getCell().y(),
                o.getType().id(), o.getPrice(), o.getType().range(), o.getRouteCoverage(),
                o.getAngleScore(), o.getCostEfficiency());
    }
}
