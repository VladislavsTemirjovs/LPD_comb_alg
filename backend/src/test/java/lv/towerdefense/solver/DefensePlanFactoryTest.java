package lv.towerdefense.solver;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefensePlanFactoryTest {

    private final Scenario scenario = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    @Test
    void precomputeTimeIsRecorded() {
        assertThat(DefensePlanFactory.fromScenario(scenario).getPrecomputeMillis()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void notImplementedCriteriaScoreZeroInTheLayout() {
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario);
        plan.getPlacements().getFirst().setOption(plan.getTowerOptions().get(1));
        for (var c : lv.towerdefense.domain.Criterion.values()) {
            if (!c.isImplemented()) {
                assertThat(plan.criterionRaw(c)).as(c.name()).isZero();
            }
        }
    }

    @Test
    void costEfficiencyIsRelativeToTheBestOption() {
        // independent Python cross-check: best option = 11 path cells per 50 (archer) -> 1000
        var byId = DefensePlanFactory.fromScenario(scenario).getTowerOptions().stream()
                .collect(Collectors.toMap(TowerOption::getId, TowerOption::getCostEfficiency));
        assertThat(byId).containsEntry("c4-2/archer", 909).containsEntry("c3-3/cannon", 591)
                .containsEntry("c1-0/archer", 364).containsEntry("c1-0/cannon", 182).containsEntry("c2-5/ice", 455)
                .containsEntry("c2-5/magic", 455).containsEntry("EMPTY", 0);
        assertThat(byId).containsValue(1000);
        assertThat(byId.values()).allMatch(v -> v >= 0 && v <= 1000);
    }

    @Test
    void createsOneSlotPerAllowedTowerAllUnassigned() {
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario);

        assertThat(plan.getPlacements()).hasSize(scenario.maxTowers());
        assertThat(plan.getPlacements()).extracting(TowerPlacement::getId)
                .containsExactly("slot-0", "slot-1", "slot-2", "slot-3");
        assertThat(plan.getPlacements()).allMatch(p -> p.getOption() == null);
        assertThat(plan.getScore()).isNull();
    }

    @Test
    void valueRangeIsEmptyFirstThenEveryCellTypePair() {
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario);
        var options = plan.getTowerOptions();

        // 1 EMPTY + 41 derived cells x 4 catalog types
        assertThat(options).hasSize(1 + 41 * 4);
        assertThat(options.getFirst()).isSameAs(TowerOption.EMPTY);
        assertThat(options.subList(1, 5)).extracting(TowerOption::getId)
                .containsExactly("c0-0/archer", "c0-0/cannon", "c0-0/magic", "c0-0/ice");
        assertThat(options.stream().map(TowerOption::getId).collect(Collectors.toSet())).hasSize(options.size());
    }

    @Test
    void noOptionLiesOnRouteOrOutsideBuildableCells() {
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario);
        Set<Position> route = new HashSet<>(scenario.map().pathCells());
        Set<String> buildableIds = scenario.map().buildableCells().stream()
                .map(c -> c.id()).collect(Collectors.toSet());

        plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).forEach(o -> {
            assertThat(route).doesNotContain(o.getCell().position());
            assertThat(buildableIds).contains(o.getCell().id());
        });
    }
}
