package lv.towerdefense.scenario;

import lv.towerdefense.domain.Scenario;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Reads scenario JSON files and validates them. Unknown JSON properties are rejected so typos are noticed.
 */
public final class ScenarioLoader {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private ScenarioLoader() {
    }

    /** Parses and validates a scenario; throws {@link InvalidScenarioException} if it breaks a rule. */
    public static Scenario load(InputStream json) {
        Scenario scenario = MAPPER.readValue(json, Scenario.class);
        ScenarioValidator.validate(scenario);
        return scenario;
    }

    /** Loads e.g. {@code "scenarios/xs-8x8.json"} from the classpath. */
    public static Scenario loadFromClasspath(String resourcePath) {
        try (InputStream in = ScenarioLoader.class.getClassLoader().getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalArgumentException("Scenario resource not found: " + resourcePath);
            }
            return load(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
