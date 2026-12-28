package lv.towerdefense.api;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.evaluation.WaveTable;

import java.util.Arrays;
import java.util.List;

/**
 * JSON view of a solved {@link DefensePlan}: score, budget use and the built towers.
 *
 * @param score      Timefold score text, e.g. {@code "0hard/40soft"}
 * @param feasible   true if the hard score is 0
 * @param weightPreset         preset/profile name of the weights, null for ad-hoc weights
 * @param weightsVersion       "code" for code presets, the weights file version for profiles, else null (B6v2)
 * @param normalizationVersion normalisation rule of NORMALIZED weights ("N1"), null for RAW
 * @param routes     coverage of every route (S2 detail; the minimum share is S2)
 * @param waveTable  provenance of the S4/S5 wave table (signature, RAM/FILE/COMPUTED, time, size); null without rules
 * @param pairTable  provenance of the S8 pair table; null when S8 has no weight
 * @param pairs      S8 detail: every pair of built towers with a non-zero pair value (their sum is S8's raw value)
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
        String weightPreset,
        String weightsVersion,
        String normalizationVersion,
        List<CriterionScore> criteria,
        List<RouteCoverage> routes,
        lv.towerdefense.evaluation.WaveTableCache.Info waveTable,
        lv.towerdefense.evaluation.WaveTableCache.Info pairTable,
        List<PairSynergy> pairs,
        List<Tower> towers) {

    /** One pair of built towers and its S8 value in ppm (positive: complementary; negative: redundant). */
    public record PairSynergy(String a, String b, int s8Ppm) {
    }

    /**
     * Explanation of one criterion's share of the soft score.
     *
     * @param raw        layout value S_c (sum over towers; distinct samples for S6; weakest route share in ppm for S2)
     * @param bound      fixed instance upper bound U_c (normalised mode), else {@code null}
     * @param normalized {@code S_c / U_c} (normalised mode), else {@code null}
     * @param points     soft points from this criterion; the points of all criteria add up to {@code softScore}
     */
    public record CriterionScore(String criterion, int weight, long raw, Long bound, Double normalized, long points) {
    }

    /**
     * Coverage of one route: {@code covered} of its {@code size} distinct cells are within range of a built tower.
     *
     * @param sharePpm {@code covered / size} in parts per million (S2 takes the minimum over routes)
     */
    public record RouteCoverage(String routeId, int covered, int size, int sharePpm) {
    }

    /** One built tower with its precomputed raw criterion values (S1 path coverage, S3 angle, S7 cost efficiency, S4/S5 wave 25/50 effectiveness in ppm). */
    public record Tower(String slotId, String optionId, String cellId, int x, int y,
                        String towerType, int price, double range, int routeCoverage,
                        int angleScore, int costEfficiency, int wave25, int wave50) {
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
                plan.getWeights().name(),
                plan.getWeights().weightsVersion(),
                plan.getWeights().mode() == EvaluationWeights.Mode.NORMALIZED
                        ? EvaluationWeights.NORMALIZATION_VERSION : null,
                criteria(plan),
                plan.getRouteCoverage().entrySet().stream()
                        .map(e -> new RouteCoverage(e.getKey().routeId(), e.getValue(), e.getKey().size(),
                                e.getKey().ppm(e.getValue())))
                        .toList(),
                plan.getWaveTableInfo(),
                plan.getPairTableInfo(),
                pairs(plan),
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

    private static List<PairSynergy> pairs(DefensePlan plan) {
        List<TowerOption> built = plan.getPlacements().stream().filter(TowerPlacement::isActive)
                .map(TowerPlacement::getOption).toList();
        List<PairSynergy> out = new java.util.ArrayList<>();
        for (int i = 0; i < built.size(); i++) {
            for (int j = i + 1; j < built.size(); j++) {
                int v = built.get(i).pairSynergyPpm(built.get(j));
                if (v != 0) {
                    out.add(new PairSynergy(built.get(i).getId(), built.get(j).getId(), v));
                }
            }
        }
        return out;
    }

    private static Tower toTower(TowerPlacement p) {
        TowerOption o = p.getOption();
        return new Tower(p.getId(), o.getId(), o.getCell().id(), o.getCell().x(), o.getCell().y(),
                o.getType().id(), o.getPrice(), o.getType().range(), o.getRouteCoverage(),
                o.getAngleScore(), o.getCostEfficiency(), o.getWaveEffectivenessPpm(WaveTable.S4_WAVE),
                o.getWaveEffectivenessPpm(WaveTable.S5_WAVE));
    }
}
