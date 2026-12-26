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

class DefensePlanFactoryTest {

    private final Scenario scenario = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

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

        // 1 EMPTY + 21 cells x 2 types
        assertThat(options).hasSize(1 + 21 * 2);
        assertThat(options.getFirst()).isSameAs(TowerOption.EMPTY);
        assertThat(options.get(1).getId()).isEqualTo("c01/arrow");
        assertThat(options.get(2).getId()).isEqualTo("c01/cannon");
        assertThat(options.stream().map(TowerOption::getId).collect(Collectors.toSet())).hasSize(options.size());
    }

    @Test
    void noOptionLiesOnRouteOrOutsideBuildableCells() {
        DefensePlan plan = DefensePlanFactory.fromScenario(scenario);
        Set<Position> route = new HashSet<>(scenario.map().route());
        Set<String> buildableIds = scenario.map().buildableCells().stream()
                .map(c -> c.id()).collect(Collectors.toSet());

        plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).forEach(o -> {
            assertThat(route).doesNotContain(o.getCell().position());
            assertThat(buildableIds).contains(o.getCell().id());
        });
    }
}
