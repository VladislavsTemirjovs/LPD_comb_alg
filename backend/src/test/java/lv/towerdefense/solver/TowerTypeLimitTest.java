package lv.towerdefense.solver;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import ai.timefold.solver.core.api.solver.SolverFactory;
import ai.timefold.solver.core.config.solver.SolverConfig;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;
import lv.towerdefense.domain.TowerTypeLimits;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** U1 — the user's tower type limits as hard rule H4. */
class TowerTypeLimitTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

    private static SolverConfig config(int steps) {
        return SolverConfig.createFromXmlResource("solverConfig.xml")
                .withTerminationConfig(new TerminationConfig().withStepCountLimit(steps));
    }

    private static HardSoftScore score(DefensePlan plan) {
        return SolutionManager.<DefensePlan, HardSoftScore>create(SolverFactory.create(config(1))).update(plan);
    }

    private DefensePlan withLayout(List<String> ids, TowerTypeLimits limits) {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        plan.setTypeLimits(limits);
        for (int i = 0; i < plan.getPlacements().size(); i++) {
            String id = i < ids.size() ? ids.get(i) : null;
            plan.getPlacements().get(i).setOption(id == null ? TowerOption.EMPTY : plan.getTowerOptions().stream()
                    .filter(o -> o.getId().equals(id)).findFirst().orElseThrow());
        }
        return plan;
    }

    private int price(String type) {
        return xs.towerTypes().stream().filter(t -> t.id().equals(type)).findFirst().orElseThrow().price();
    }

    @Test
    void penaltyIsTheMoneyOfTheTowersAboveTheLimitAndNoLimitsChangeNothing() {
        List<String> layout = List.of("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer");
        HardSoftScore free = score(withLayout(layout, TowerTypeLimits.NONE));
        assertThat(free).isEqualTo(HardSoftScore.of(0, 650_143));   // the exhaustive S1–S8 optimum, unchanged
        HardSoftScore one = score(withLayout(layout, new TowerTypeLimits(Map.of("cannon", 1))));
        assertThat(one.hardScore()).isEqualTo(-price("cannon"));
        assertThat(one.softScore()).isEqualTo(free.softScore());   // H4 never changes the soft score
        HardSoftScore none = score(withLayout(layout, new TowerTypeLimits(Map.of("cannon", 0, "archer", 1))));
        assertThat(none.hardScore()).isEqualTo(-2 * price("cannon") - price("archer"));
        HardSoftScore ok = score(withLayout(layout, new TowerTypeLimits(Map.of("cannon", 2, "magic", 0))));
        assertThat(ok.hardScore()).isZero();
    }

    @Test
    void solverRespectsTheChosenTowerTypes() {
        DefensePlan plan = DefensePlanFactory.fromScenario(xs, EvaluationWeights.preset("PROFILE_S1_S8"));
        plan.setTypeLimits(new TowerTypeLimits(Map.of("cannon", 0, "archer", 1)));
        DefensePlan solved = SolverFactory.<DefensePlan>create(config(2_000)).buildSolver().solve(plan);
        assertThat(solved.getScore().hardScore()).isZero();
        List<String> types = solved.getPlacements().stream().filter(TowerPlacement::isActive)
                .map(p -> p.getOption().getType().id()).toList();
        assertThat(types).doesNotContain("cannon").isNotEmpty();
        assertThat(types.stream().filter("archer"::equals).count()).isLessThanOrEqualTo(1);
        assertThat(solved.getTypeLimits().maxOf("cannon")).isZero();
    }

    @Test
    void limitsAreValidated() {
        assertThat(TowerTypeLimits.of(null, xs.towerTypes())).isSameAs(TowerTypeLimits.NONE);
        assertThat(TowerTypeLimits.of(Map.of("ice", 0), xs.towerTypes()).maxOf("archer")).isEqualTo(Integer.MAX_VALUE);
        assertThatThrownBy(() -> TowerTypeLimits.of(Map.of("laser", 1), xs.towerTypes()))
                .hasMessageContaining("unknown tower type");
        assertThatThrownBy(() -> new TowerTypeLimits(Map.of("ice", -1))).hasMessageContaining(">= 0");
    }
}
