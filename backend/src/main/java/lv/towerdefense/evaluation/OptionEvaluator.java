package lv.towerdefense.evaluation;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.TowerType;

import java.util.List;

/**
 * Computes the precomputed single-tower metrics of one (cell, tower type) option: S1 and the covered path cells
 * (also used by S6) and S3. S7 needs all options and is added by the plan factory.
 */
public final class OptionEvaluator {

    private OptionEvaluator() {
    }

    public static OptionMetrics evaluate(BuildableCell cell, TowerType type, PathSamples samples) {
        Position p = cell.position();
        List<Integer> covered = RouteCoverage.coveredSampleIndices(p, type.range(), samples.cells());
        return new OptionMetrics(covered.size(), AngleScore.compute(p, type.range(), samples), covered);
    }
}
