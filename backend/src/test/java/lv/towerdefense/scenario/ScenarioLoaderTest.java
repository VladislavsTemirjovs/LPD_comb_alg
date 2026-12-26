package lv.towerdefense.scenario;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Scenario;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScenarioLoaderTest {

    @Test
    void loadsXsFixture() {
        Scenario s = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");

        assertThat(s.id()).isEqualTo("xs-8x8");
        assertThat(s.map().width()).isEqualTo(8);
        assertThat(s.map().height()).isEqualTo(8);
        assertThat(s.budget()).isEqualTo(300);
        assertThat(s.maxTowers()).isEqualTo(4);
        assertThat(s.towerTypes()).extracting("id").containsExactly("arrow", "cannon");
        assertThat(s.map().route()).hasSize(23);
        assertThat(s.map().route().getFirst()).isEqualTo(new Position(0, 1));
        assertThat(s.map().route().getLast()).isEqualTo(new Position(7, 6));
        assertThat(s.map().buildableCells()).hasSize(21);
    }

    @Test
    void xsFixtureRouteIsContinuous() {
        Scenario s = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
        var route = s.map().route();
        for (int i = 1; i < route.size(); i++) {
            assertThat(route.get(i - 1).isOrthogonallyAdjacentTo(route.get(i)))
                    .as("route[%d] -> route[%d]", i - 1, i).isTrue();
        }
    }

    @Test
    void rejectsUnknownJsonProperty() {
        String json = """
                {"id":"x","name":"x","budget":10,"maxTowers":1,"towerTypes":[],"map":null,"typo":1}
                """;
        assertThatThrownBy(() -> ScenarioLoader.load(stream(json)))
                .hasMessageContaining("typo");
    }

    @Test
    void invalidJsonScenarioIsRejectedByValidator() {
        String json = """
                {"id":"bad","name":"bad","budget":-1,"maxTowers":1,
                 "towerTypes":[{"id":"a","name":"A","price":10,"range":1.0}],
                 "map":{"width":3,"height":1,"route":[{"x":0,"y":0},{"x":2,"y":0}],
                        "buildableCells":[{"id":"c1","x":1,"y":0}]}}
                """;
        assertThatThrownBy(() -> ScenarioLoader.load(stream(json)))
                .isInstanceOf(InvalidScenarioException.class)
                .hasMessageContaining("budget must be >= 0")
                .hasMessageContaining("route is not continuous");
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
