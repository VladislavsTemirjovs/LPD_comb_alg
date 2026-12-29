package lv.towerdefense.api;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.EvaluationWeights;
import lv.towerdefense.domain.Scenario;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * C2 — read-only catalog for the frontend: built-in scenarios (with map, tower types, rules and buildable cells) and
 * the weight presets/profiles a job or an evaluation may name.
 */
@RestController
@RequestMapping("/api")
public class CatalogController {

    /** A named weight vector; {@code weights} lists only criteria with a positive weight. */
    public record WeightPreset(String name, String weightsVersion, String mode, Map<String, Integer> weights) {
    }

    private final ScenarioCatalog scenarios;
    private final TimefoldFeatures features;

    public CatalogController(ScenarioCatalog scenarios, TimefoldFeatures features) {
        this.scenarios = scenarios;
        this.features = features;
    }

    /** Service status for the UI: whether score analysis (Timefold Enterprise license) is available. */
    @GetMapping("/info")
    public TimefoldFeatures.Info info() {
        return features.info();
    }

    @GetMapping("/scenarios")
    public List<ScenarioCatalog.ScenarioSummary> scenarios() {
        return scenarios.list();
    }

    /** The validated scenario as the solver sees it (map, routes, buildable cells, tower types, targeting, rules). */
    @GetMapping("/scenarios/{id}")
    public Scenario scenario(@PathVariable String id) {
        return scenarios.get(id);
    }

    /** Local search variants a job may choose (C3); the first is the default. */
    @GetMapping("/algorithms")
    public List<String> algorithms() {
        return Arrays.stream(lv.towerdefense.solver.Algorithm.values()).map(Enum::name).toList();
    }

    @GetMapping("/weights")
    public List<WeightPreset> weights() {
        return EvaluationWeights.presetNames().stream().map(name -> {
            EvaluationWeights w = EvaluationWeights.preset(name);
            Map<String, Integer> m = new LinkedHashMap<>();
            Arrays.stream(Criterion.values()).filter(c -> w.weight(c) > 0).forEach(c -> m.put(c.name(), w.weight(c)));
            return new WeightPreset(name, w.weightsVersion(), w.mode().name(), m);
        }).toList();
    }
}
