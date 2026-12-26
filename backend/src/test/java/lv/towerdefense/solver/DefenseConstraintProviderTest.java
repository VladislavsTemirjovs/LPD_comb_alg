package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.score.stream.test.ConstraintVerifier;
import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.DefenseLimits;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.evaluation.RouteCoverage;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DefenseConstraintProviderTest {

    private static final TowerType ARROW = new TowerType("arrow", "Arrow", 50, 2.0);
    private static final TowerType CANNON = new TowerType("cannon", "Cannon", 100, 3.0);
    private static final TowerType ODD = new TowerType("odd", "Odd", 101, 1.0);

    private static final BuildableCell C1 = new BuildableCell("c1", 0, 0);
    private static final BuildableCell C2 = new BuildableCell("c2", 2, 0);
    private static final BuildableCell C3 = new BuildableCell("c3", 0, 2);
    private static final BuildableCell C4 = new BuildableCell("c4", 2, 2);

    private static final DefenseLimits LIMITS = new DefenseLimits(300, 4);

    // 3x3 map, vertical route through the middle column; C1..C4 are the four corners.
    // From any corner: arrow (r=2) covers 2 route cells (d=1, sqrt2), cannon (r=3) covers all 3 (also sqrt5).
    private static final List<Position> ROUTE = List.of(new Position(1, 0), new Position(1, 1), new Position(1, 2));

    private final ConstraintVerifier<DefenseConstraintProvider, DefensePlan> verifier =
            ConstraintVerifier.build(new DefenseConstraintProvider(), DefensePlan.class, TowerPlacement.class);

    private static int slotCounter = 0;

    private static TowerPlacement slot(BuildableCell cell, TowerType type) {
        int coverage = RouteCoverage.coveredSamples(cell.position(), type.range(), ROUTE);
        return new TowerPlacement("slot-" + slotCounter++, TowerOption.of(cell, type, coverage));
    }

    private static TowerPlacement empty() {
        return new TowerPlacement("slot-" + slotCounter++, TowerOption.EMPTY);
    }

    private static TowerPlacement unassigned() {
        return new TowerPlacement("slot-" + slotCounter++);
    }

    @Nested
    class TowerCollision {

        @Test
        void emptyLayoutHasNoCollision() {
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, empty(), empty(), empty(), empty())
                    .penalizesBy(0);
        }

        @Test
        void towersOnDifferentCellsDoNotCollide() {
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, ARROW), slot(C4, ARROW))
                    .penalizesBy(0);
        }

        @Test
        void twoTowersOnSameCellArePenalizedByCheaperPrice() {
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, ARROW), slot(C1, CANNON))
                    .penalizesBy(50);
        }

        @Test
        void sameOptionTwiceIsACollision() {
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, CANNON), slot(C1, CANNON))
                    .penalizesBy(100);
        }

        @Test
        void threeTowersOnSameCellGiveThreePairs() {
            // pairs: (50,50)->50, (50,100)->50, (50,100)->50
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, ARROW), slot(C1, ARROW), slot(C1, CANNON))
                    .penalizes(3);
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, ARROW), slot(C1, ARROW), slot(C1, CANNON))
                    .penalizesBy(150);
        }

        @Test
        void emptyOrUnassignedSlotsNeverCollide() {
            verifier.verifyThat(DefenseConstraintProvider::towerCollision)
                    .given(LIMITS, slot(C1, ARROW), empty(), empty(), unassigned())
                    .penalizesBy(0);
        }
    }

    @Nested
    class BudgetOverflow {

        @Test
        void emptyLayoutCostsNothing() {
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, empty(), empty(), empty(), empty())
                    .penalizesBy(0);
        }

        @Test
        void underBudgetIsFeasible() {
            // 50 + 50 + 100 = 200 <= 300
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, ARROW), slot(C2, ARROW), slot(C3, CANNON), empty())
                    .penalizesBy(0);
        }

        @Test
        void exactlyBudgetIsFeasible() {
            // 100 + 100 + 100 = 300
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, CANNON), empty())
                    .penalizesBy(0);
        }

        @Test
        void oneUnitOverBudgetIsPenalizedByOne() {
            // 101 + 100 + 100 = 301
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, ODD), slot(C2, CANNON), slot(C3, CANNON))
                    .penalizesBy(1);
        }

        @Test
        void overflowIsPenalizedByMagnitudeNotByCount() {
            // 350 -> 50 over; 400 -> 100 over. Both are a single match, but different penalties.
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, CANNON), slot(C4, ARROW))
                    .penalizesBy(50);
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, CANNON), slot(C4, CANNON))
                    .penalizes(1);
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, CANNON), slot(C4, CANNON))
                    .penalizesBy(100);
        }

        @Test
        void zeroBudgetPenalizesAnyTower() {
            verifier.verifyThat(DefenseConstraintProvider::budgetOverflow)
                    .given(new DefenseLimits(0, 4), slot(C1, ARROW))
                    .penalizesBy(50);
        }
    }

    @Nested
    class RouteCoverageS1 {

        @Test
        void rewardEqualsPrecomputedCoverageOfOneTower() {
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, slot(C1, ARROW))
                    .rewardsWith(2);
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, slot(C1, CANNON))
                    .rewardsWith(3);
        }

        @Test
        void towerCoveringMoreSamplesScoresHigherAllElseEqual() {
            // same cell, same slot count, only the range differs
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, slot(C2, CANNON), empty())
                    .rewardsWith(3);
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, slot(C2, ARROW), empty())
                    .rewardsWith(2);
        }

        @Test
        void rewardsOfSeveralTowersAddUpEvenIfTheyOverlap() {
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, slot(C1, CANNON), slot(C2, CANNON), slot(C3, ARROW))
                    .rewardsWith(8);
        }

        @Test
        void emptyAndUnassignedSlotsEarnNothing() {
            verifier.verifyThat(DefenseConstraintProvider::routeCoverage)
                    .given(LIMITS, empty(), empty(), unassigned())
                    .rewardsWith(0);
        }
    }

    @Nested
    class WholeSolution {

        private DefensePlan plan(TowerPlacement... placements) {
            var map = new GameMap(3, 3, ROUTE, List.of(C1, C2, C3, C4));
            var scenario = new Scenario("t", "test", map, List.of(ARROW, CANNON), LIMITS.budget(), LIMITS.maxTowers());
            return new DefensePlan("t", map, scenario.towerTypes(), LIMITS.budget(), LIMITS.maxTowers(),
                    DefensePlanFactory.buildOptions(scenario), List.of(placements));
        }

        @Test
        void collisionAndOverflowAddUpInTheHardScore() {
            // cells: c1 twice (collision 100), total 100+100+100+100 = 400 -> overflow 100; S1 = 4 x 3
            verifier.verifyThat()
                    .givenSolution(plan(slot(C1, CANNON), slot(C1, CANNON), slot(C2, CANNON), slot(C3, CANNON)))
                    .scores(HardSoftScore.of(-200, 12));
        }

        @Test
        void feasibleLayoutScoresZeroHardAndItsCoverage() {
            // 100+100+50+50 = 300 = budget; S1 = 3 + 3 + 2 + 2
            verifier.verifyThat()
                    .givenSolution(plan(slot(C1, CANNON), slot(C2, CANNON), slot(C3, ARROW), slot(C4, ARROW)))
                    .scores(HardSoftScore.of(0, 10));
        }

        @Test
        void emptyLayoutScoresZero() {
            verifier.verifyThat()
                    .givenSolution(plan(empty(), empty(), empty(), empty()))
                    .scores(HardSoftScore.ZERO);
        }

        @Test
        void towerCountCannotExceedMaxTowersBecauseThereAreOnlyMaxTowersSlots() {
            DefensePlan full = plan(slot(C1, ARROW), slot(C2, ARROW), slot(C3, ARROW), slot(C4, ARROW));
            assertThat(full.getPlacements()).hasSize(full.getMaxTowers());
            assertThat(full.getActiveTowerCount()).isLessThanOrEqualTo(full.getMaxTowers());
        }
    }
}
