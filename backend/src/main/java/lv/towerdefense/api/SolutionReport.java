package lv.towerdefense.api;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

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
        List<Tower> towers) {

    /** One built tower. {@code routeCoverage} is its precomputed S1 value. */
    public record Tower(String slotId, String optionId, String cellId, int x, int y,
                        String towerType, int price, double range, int routeCoverage) {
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
                towers);
    }

    private static Tower toTower(TowerPlacement p) {
        TowerOption o = p.getOption();
        return new Tower(p.getId(), o.getId(), o.getCell().id(), o.getCell().x(), o.getCell().y(),
                o.getType().id(), o.getPrice(), o.getType().range(), o.getRouteCoverage());
    }
}
