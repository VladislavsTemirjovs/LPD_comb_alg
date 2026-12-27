package lv.towerdefense.scenario;

import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerType;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Reads scenario JSON files (schema version 2) and validates them. Unknown JSON properties are rejected so typos
 * are noticed.
 * <p>
 * Steps: parse the file → load the rules catalog it names → keep the allowed tower types (catalog order unless the
 * scenario lists them) → merge default targeting with the scenario's overrides → derive buildable cells → validate.
 * Files without {@code schemaVersion} (the old v1 format) are refused: per decision Q-R1-12 every scenario uses
 * derived cells and the catalog.
 */
public final class ScenarioLoader {

    public static final int SCHEMA_VERSION = 2;

    private static final Pattern RULES_VERSION = Pattern.compile("[A-Za-z0-9._-]+");

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private ScenarioLoader() {
    }

    /** Parses and validates a scenario; throws {@link InvalidScenarioException} if it breaks a rule. */
    public static Scenario load(InputStream json) {
        return resolve(MAPPER.readValue(json, ScenarioFile.class));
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

    /** Loads the rules catalog {@code rules/<version>.json} from the classpath. */
    public static GameRules loadRules(String version) {
        if (version == null || !RULES_VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("invalid rules version '" + version + "'");
        }
        String path = "rules/" + version + ".json";
        try (InputStream in = ScenarioLoader.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalArgumentException("rules catalog not found: " + path);
            }
            GameRules rules = MAPPER.readValue(in, GameRules.class);
            if (!version.equals(rules.version())) {
                throw new IllegalArgumentException(path + " declares version '" + rules.version() + "'");
            }
            return rules;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Turns a parsed file into a validated {@link Scenario}. */
    static Scenario resolve(ScenarioFile file) {
        String id = file.id() == null ? "?" : file.id();
        List<String> errors = new ArrayList<>();
        if (!Objects.equals(file.schemaVersion(), SCHEMA_VERSION)) {
            throw new InvalidScenarioException(id, List.of("schemaVersion must be " + SCHEMA_VERSION + ", was "
                    + file.schemaVersion() + " (v1 files with an explicit route/buildableCells/towerTypes are no"
                    + " longer supported)"));
        }
        if (file.map() == null) {
            throw new InvalidScenarioException(id, List.of("map is missing"));
        }
        if (file.map().buildableCells() != null) {
            errors.add("map.buildableCells must be omitted: buildable cells are always derived");
        }
        GameRules rules;
        try {
            rules = loadRules(file.rules());
        } catch (IllegalArgumentException | JacksonException e) {
            throw new InvalidScenarioException(id, List.of("rules: " + e.getMessage()));
        }
        List<TowerType> types = selectTowerTypes(rules, file.allowedTowerTypes(), errors);
        Map<String, TargetPriority> targeting = new LinkedHashMap<>();
        if (rules.defaultTargeting() != null) {
            rules.defaultTargeting().forEach((k, v) -> {
                if (types.stream().anyMatch(t -> t.id().equals(k))) {
                    targeting.put(k, v);
                }
            });
        }
        if (file.targeting() != null) {
            targeting.putAll(file.targeting());
        }
        if (!errors.isEmpty()) {
            throw new InvalidScenarioException(id, errors);
        }
        GameMap map = GameMap.derive(file.map().width(), file.map().height(), file.map().obstacles(),
                file.map().routes());
        RouteAssignment assignment = file.routeAssignment() == null ? RouteAssignment.ROUND_ROBIN
                : file.routeAssignment();
        Scenario scenario = new Scenario(file.id(), file.name(), map, types, file.budget(), file.maxTowers(),
                targeting, rules, assignment);
        ScenarioValidator.validate(scenario);
        return scenario;
    }

    private static List<TowerType> selectTowerTypes(GameRules rules, List<String> allowed, List<String> errors) {
        List<TowerType> catalog = rules.towerTypes() == null ? List.of() : rules.towerTypes();
        if (allowed == null) {
            return catalog;
        }
        List<TowerType> result = new ArrayList<>();
        for (String typeId : allowed) {
            TowerType match = catalog.stream().filter(t -> t.id().equals(typeId)).findFirst().orElse(null);
            if (match == null) {
                errors.add("allowedTowerTypes: unknown tower type '" + typeId + "' (rules " + rules.version() + ")");
            } else if (result.contains(match)) {
                errors.add("allowedTowerTypes: duplicate tower type '" + typeId + "'");
            } else {
                result.add(match);
            }
        }
        return result;
    }
}
