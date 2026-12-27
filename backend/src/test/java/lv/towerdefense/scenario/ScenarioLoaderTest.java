package lv.towerdefense.scenario;

import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerKind;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScenarioLoaderTest {

    /** Small v2 scenario; {@code %s} is replaced by extra top-level properties. */
    private static String v2(String extra) {
        return """
                {"schemaVersion":2,"id":"t","name":"t","rules":"r1-0.1","budget":200,"maxTowers":2,%s
                 "map":{"width":4,"height":3,"obstacles":[{"x":0,"y":0}],
                        "routes":[{"id":"a","cells":[{"x":0,"y":1},{"x":1,"y":1},{"x":2,"y":1},{"x":3,"y":1}]},
                                  {"id":"b","cells":[{"x":2,"y":2},{"x":2,"y":1},{"x":3,"y":1}]}]}}
                """.formatted(extra);
    }

    @Test
    void loadsXsFixture() {
        Scenario s = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

        assertThat(s.id()).isEqualTo("xs-8x8");
        assertThat(s.map().width()).isEqualTo(8);
        assertThat(s.map().height()).isEqualTo(8);
        assertThat(s.budget()).isEqualTo(300);
        assertThat(s.maxTowers()).isEqualTo(4);
        assertThat(s.towerTypes()).extracting("id").containsExactly("archer", "cannon", "magic", "ice");
        assertThat(s.map().routes()).hasSize(1);
        var route = s.map().routes().getFirst();
        assertThat(route.id()).isEqualTo("main");
        assertThat(route.cells()).hasSize(23);
        assertThat(route.cells().getFirst()).isEqualTo(new Position(0, 1));
        assertThat(route.base()).isEqualTo(new Position(7, 6));
        // 64 cells - 23 route cells, no obstacles (decision Q-R1-12: always derived)
        assertThat(s.map().buildableCells()).hasSize(41);
        assertThat(s.rules().version()).isEqualTo("r1-0.2");
        assertThat(s.routeAssignment()).isEqualTo(RouteAssignment.ROUND_ROBIN);
        assertThat(s.targeting()).containsEntry("magic", TargetPriority.STRONGEST)
                .containsEntry("archer", TargetPriority.FIRST);
    }

    @Test
    void rulesCatalogHoldsTheApprovedR1Numbers() {
        GameRules r = ScenarioLoader.loadRules("r1-0.1");
        assertThat(r.baseHp()).isEqualTo(100);
        assertThat(r.tickSeconds()).isEqualTo(0.05);
        assertThat(r.towerTypes()).extracting("id", "price", "range")
                .containsExactly(org.assertj.core.groups.Tuple.tuple("archer", 50, 2.5),
                        org.assertj.core.groups.Tuple.tuple("cannon", 100, 3.0),
                        org.assertj.core.groups.Tuple.tuple("magic", 90, 2.5),
                        org.assertj.core.groups.Tuple.tuple("ice", 70, 2.0));
        assertThat(r.towerTypes().get(1).stats().kind()).isEqualTo(TowerKind.CANNON);
        assertThat(r.towerTypes().get(1).stats().splashMinFraction()).isEqualTo(0.4);
        assertThat(r.towerTypes().get(3).stats().damage()).isZero();
        assertThat(r.enemyTypes()).extracting("id").containsExactly("normal", "fast", "armored", "tank");
        assertThat(r.enemyTypes().get(2).physicalArmor()).isEqualTo(0.5);
        assertThat(r.enemyTypes().get(3).leakDamage()).isEqualTo(5);
        assertThat(r.waves().waves()).isEqualTo(50);
        assertThat(r.waves().pauseBetweenWaves()).isEqualTo(2.0);
    }

    @Test
    void multiRouteMapWithObstacleDerivesCells() {
        Scenario s = ScenarioLoader.load(stream(v2("")));
        // 12 cells - 5 distinct path cells - 1 obstacle
        assertThat(s.map().pathCells()).hasSize(5);
        assertThat(s.map().buildableCells()).hasSize(6);
        assertThat(s.map().buildableCells()).extracting("id")
                .containsExactly("c1-0", "c2-0", "c3-0", "c0-2", "c1-2", "c3-2");
    }

    @Test
    void allowedTowerTypesAndTargetingOverride() {
        Scenario s = ScenarioLoader.load(stream(v2("""
                "allowedTowerTypes":["ice","archer"],"targeting":{"archer":"WEAKEST"},
                "routeAssignment":{"mode":"SHARES","shares":{"a":2,"b":1}},""")));
        assertThat(s.towerTypes()).extracting("id").containsExactly("ice", "archer");
        assertThat(s.targeting()).containsOnlyKeys("ice", "archer").containsEntry("archer", TargetPriority.WEAKEST)
                .containsEntry("ice", TargetPriority.FIRST);
        assertThat(s.routeAssignment().mode()).isEqualTo(RouteAssignment.Mode.SHARES);
    }

    @Test
    void unknownAllowedTowerTypeIsRejected() {
        assertThatThrownBy(() -> ScenarioLoader.load(stream(v2("\"allowedTowerTypes\":[\"laser\"],"))))
                .isInstanceOf(InvalidScenarioException.class).hasMessageContaining("unknown tower type 'laser'");
    }

    @Test
    void targetingForTowerTypeNotInScenarioIsRejected() {
        assertThatThrownBy(() -> ScenarioLoader.load(stream(v2(
                "\"allowedTowerTypes\":[\"archer\"],\"targeting\":{\"ice\":\"LAST\"},"))))
                .isInstanceOf(InvalidScenarioException.class).hasMessageContaining("targeting: unknown tower type 'ice'");
    }

    @Test
    void schemaVersion1IsRejected() {
        String v1 = """
                {"id":"old","name":"old","budget":10,"maxTowers":1,"map":{"width":3,"height":1}}
                """;
        assertThatThrownBy(() -> ScenarioLoader.load(stream(v1)))
                .isInstanceOf(InvalidScenarioException.class).hasMessageContaining("schemaVersion must be 2");
    }

    @Test
    void explicitBuildableCellsAreRejected() {
        String json = v2("").replace("\"obstacles\"", "\"buildableCells\":[{\"id\":\"c\",\"x\":1,\"y\":0}],\"obstacles\"");
        assertThatThrownBy(() -> ScenarioLoader.load(stream(json)))
                .isInstanceOf(InvalidScenarioException.class).hasMessageContaining("always derived");
    }

    @Test
    void unknownRulesVersionIsRejected() {
        assertThatThrownBy(() -> ScenarioLoader.load(stream(v2("").replace("r1-0.1", "r9-9"))))
                .isInstanceOf(InvalidScenarioException.class).hasMessageContaining("rules catalog not found");
        assertThatThrownBy(() -> ScenarioLoader.loadRules("../x"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsUnknownJsonProperty() {
        assertThatThrownBy(() -> ScenarioLoader.load(stream(v2("\"typo\":1,"))))
                .hasMessageContaining("typo");
    }

    @Test
    void invalidJsonScenarioIsRejectedByValidator() {
        String json = v2("").replace("\"budget\":200", "\"budget\":-1").replace("{\"x\":1,\"y\":1},{\"x\":2,\"y\":1}",
                "{\"x\":2,\"y\":1}");
        assertThatThrownBy(() -> ScenarioLoader.load(stream(json)))
                .isInstanceOf(InvalidScenarioException.class)
                .hasMessageContaining("budget must be >= 0")
                .hasMessageContaining("route 'a' is not continuous");
    }

    @Test
    void missingResourceFails() {
        assertThatThrownBy(() -> ScenarioLoader.loadFromClasspath("scenarios/does-not-exist.json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static ByteArrayInputStream stream(String json) {
        return new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
    }
}
