package lv.towerdefense.api;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.scenario.ScenarioLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * C2 — the scenarios shipped with the server ({@code classpath:scenarios/<id>.json}) and the shared rule for a request
 * that names a built-in scenario or carries one inline. Parsed scenarios are immutable and kept in memory.
 */
@Component
public class ScenarioCatalog {

    private static final Logger LOG = LoggerFactory.getLogger(ScenarioCatalog.class);
    private static final Pattern SCENARIO_ID = Pattern.compile("[a-z0-9][a-z0-9-]{0,63}");

    /** One line of the catalog: enough to choose a scenario and to size its map. */
    public record ScenarioSummary(String id, String name, int width, int height, int routes, int buildableCells,
                                  int towerTypes, int budget, int maxTowers, String rules) {
        static ScenarioSummary of(Scenario s) {
            return new ScenarioSummary(s.id(), s.name(), s.map().width(), s.map().height(), s.map().routes().size(),
                    s.map().buildableCells().size(), s.towerTypes().size(), s.budget(), s.maxTowers(),
                    s.rules() == null ? null : s.rules().version());
        }
    }

    private final Map<String, Scenario> loaded = new ConcurrentHashMap<>();

    /** Ids of the built-in scenarios (file names without {@code .json}), sorted. */
    public List<String> ids() {
        try {
            TreeSet<String> ids = new TreeSet<>();
            for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath*:scenarios/*.json")) {
                String name = r.getFilename();
                if (name != null && name.endsWith(".json")) {
                    String id = name.substring(0, name.length() - ".json".length());
                    if (SCENARIO_ID.matcher(id).matches()) {
                        ids.add(id);
                    }
                }
            }
            return List.copyOf(ids);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Summaries of every built-in scenario that loads; one that breaks a rule is logged and left out. */
    public List<ScenarioSummary> list() {
        List<ScenarioSummary> out = new ArrayList<>();
        for (String id : ids()) {
            try {
                out.add(ScenarioSummary.of(get(id)));
            } catch (RuntimeException e) {
                LOG.warn("built-in scenario {} skipped: {}", id, e.getMessage());
            }
        }
        out.sort(Comparator.comparing((ScenarioSummary s) -> s.width() * s.height()).thenComparing(ScenarioSummary::id));
        return out;
    }

    /**
     * @throws IllegalArgumentException for an id that is not a plain scenario name
     * @throws NoSuchElementException   when no such scenario is shipped
     */
    public Scenario get(String id) {
        if (id == null || !SCENARIO_ID.matcher(id).matches()) {
            throw new IllegalArgumentException("invalid scenario id '" + id + "'");
        }
        Scenario cached = loaded.get(id);
        if (cached != null) {
            return cached;
        }
        if (getClass().getClassLoader().getResource("scenarios/" + id + ".json") == null) {
            throw new NoSuchElementException("unknown scenario '" + id + "', known: " + ids());
        }
        Scenario s = ScenarioLoader.loadFromClasspath("scenarios/" + id + ".json");
        loaded.putIfAbsent(id, s);
        return s;
    }

    /** Upper bound of a budget override (keeps a request from asking for absurd candidate sets). */
    static final int MAX_BUDGET = 1_000_000;

    /**
     * C3 settings: the scenario with another budget, tower count or targeting (null = keep). Targeting entries are
     * merged over the scenario's own (per tower type, chosen by the user, never optimised). The id stays the same; the
     * evaluation caches key on content (map, rules, targeting, budget), not on the id.
     */
    public static Scenario withOverrides(Scenario s, Integer budget, Integer maxTowers,
                                         Map<String, lv.towerdefense.domain.TargetPriority> targeting) {
        if (budget == null && maxTowers == null && (targeting == null || targeting.isEmpty())) {
            return s;
        }
        int b = budget == null ? s.budget() : budget;
        if (b < 0 || b > MAX_BUDGET) {
            throw new IllegalArgumentException("budget must be in 0.." + MAX_BUDGET + ", was " + b);
        }
        int m = maxTowers == null ? s.maxTowers() : maxTowers;
        int cells = s.map().buildableCells().size();
        if (m < 1 || m > cells) {
            throw new IllegalArgumentException("maxTowers must be in 1.." + cells + " (buildable cells), was " + m);
        }
        Map<String, lv.towerdefense.domain.TargetPriority> t = new java.util.LinkedHashMap<>(s.targeting());
        if (targeting != null) {
            java.util.Set<String> types = new java.util.HashSet<>();
            s.towerTypes().forEach(tt -> types.add(tt.id()));
            for (var e : targeting.entrySet()) {
                if (!types.contains(e.getKey()) || e.getValue() == null) {
                    throw new IllegalArgumentException("targeting: unknown tower type '" + e.getKey()
                            + "' or missing priority; tower types: " + types);
                }
                t.put(e.getKey(), e.getValue());
            }
        }
        return new Scenario(s.id(), s.name(), s.map(), s.towerTypes(), b, m, java.util.Collections.unmodifiableMap(t), s.rules(),
                s.routeAssignment());
    }

    /**
     * The scenario of a request: exactly one of a built-in id or an inline scenario document (validated by the same
     * rules as a file).
     */
    public Scenario resolve(String scenarioId, JsonNode inline) {
        if ((scenarioId == null) == (inline == null || inline.isNull())) {
            throw new IllegalArgumentException("give exactly one of scenarioId or scenario");
        }
        if (scenarioId != null) {
            try {
                return get(scenarioId);
            } catch (NoSuchElementException e) {   // a bad reference inside a request body is a 400, not a 404
                throw new IllegalArgumentException("scenario not found: " + e.getMessage(), e);
            }
        }
        return ScenarioLoader.load(new ByteArrayInputStream(inline.toString().getBytes(StandardCharsets.UTF_8)));
    }
}
