package lv.towerdefense.bench;

import lv.towerdefense.api.ScenarioCatalog;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.BattleSimulator;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** D4 — the battle-objective reference search is feasible, reproducible and never worse than its start. */
class BattleOracleTest {

    private static final Scenario SMALL = ScenarioCatalog.withOverrides(
            ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json"), 150, 2, null);

    @Test
    void climbsFromAStartWithoutLosingAndStaysFeasible() {
        List<TowerOption> start = lv.towerdefense.solver.DefensePlanFactory.fromScenario(SMALL).getTowerOptions()
                .stream().filter(o -> !o.isEmpty() && o.getPrice() <= 50).limit(1).toList();
        int startWaves = new BattleSimulator(SMALL, start).runFullBattle(false).wavesCompleted();
        BattleOracle.Result r = BattleOracle.search(SMALL, 1, 7, List.of(start));
        assertThat(r.waves()).isGreaterThanOrEqualTo(startWaves);
        Set<String> cells = new HashSet<>();
        r.layout().forEach(o -> assertThat(cells.add(o.getCell().id())).isTrue());
        assertThat(r.layout().size()).isLessThanOrEqualTo(2);
        assertThat(r.layout().stream().mapToInt(TowerOption::getPrice).sum()).isLessThanOrEqualTo(150);
        assertThat(new BattleSimulator(SMALL, r.layout()).runFullBattle(false).wavesCompleted()).isEqualTo(r.waves());

        BattleOracle.Result again = BattleOracle.search(SMALL, 1, 7, List.of(start));
        assertThat(again.layout()).isEqualTo(r.layout());
        assertThat(again.evaluations()).isEqualTo(r.evaluations());
    }
}
