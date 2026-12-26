package lv.towerdefense.scenario;

import java.util.List;

/**
 * Thrown when a scenario violates one or more validation rules. Carries every problem found, not only the first.
 */
public class InvalidScenarioException extends RuntimeException {

    private final List<String> errors;

    public InvalidScenarioException(String scenarioId, List<String> errors) {
        super("Invalid scenario '" + scenarioId + "': " + String.join("; ", errors));
        this.errors = List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}
