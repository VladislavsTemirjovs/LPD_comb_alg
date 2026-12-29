package lv.towerdefense.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C2 — scenario catalog, weight presets, layout evaluation with Timefold score analysis, battle simulation and the
 * analysis of a job's best solution.
 */
@SpringBootTest(properties = "td.jobs.min-evaluated-moves=" + SolveControllerTest.MIN_MOVES)
@AutoConfigureMockMvc
class LayoutControllerTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    /** XS S1 optimum used elsewhere (LocalSearchTest): 47 covered path samples. */
    private static final String XS_LAYOUT = "[\"c4-2/cannon\", \"c3-5/cannon\"]";

    @Autowired
    private MockMvc mvc;

    private JsonNode postJson(String path, String body) throws Exception {
        return JSON.readTree(mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** A user map as the UI uploads it: 6×4, one straight route, one obstacle, rules from the catalog. */
    private static final String MY_MAP = """
            {"schemaVersion": 2, "id": "my-map", "name": "My map", "rules": "r1-0.2", "budget": 200, "maxTowers": 2,
             "map": {"width": 6, "height": 4, "obstacles": [{"x": 0, "y": 3}],
                     "routes": [{"id": "r", "cells": [{"x": 0, "y": 1}, {"x": 1, "y": 1}, {"x": 2, "y": 1},
                                                      {"x": 3, "y": 1}, {"x": 4, "y": 1}, {"x": 5, "y": 1}]}]}}""";

    @Test
    void aUserScenarioIsValidatedAndUsableInEvaluateAndSimulate() throws Exception {
        mvc.perform(post("/api/scenarios/validate").contentType(MediaType.APPLICATION_JSON).content(MY_MAP))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("my-map"))
                .andExpect(jsonPath("$.map.buildableCells.length()").value(6 * 4 - 6 - 1))   // derived
                .andExpect(jsonPath("$.towerTypes.length()").value(4))
                .andExpect(jsonPath("$.rules.version").value("r1-0.2"));
        String broken = MY_MAP.replace("{\"x\": 3, \"y\": 1}, ", "");   // a gap in the route
        assertThat(broken).isNotEqualTo(MY_MAP);
        mvc.perform(post("/api/scenarios/validate").contentType(MediaType.APPLICATION_JSON).content(broken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("invalid scenario"))
                .andExpect(jsonPath("$.details").isNotEmpty());
        mvc.perform(post("/api/scenarios/validate").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest());
        JsonNode ev = postJson("/api/evaluate", """
                {"scenario": %s, "weights": "PROFILE_S1_S8", "towers": ["c1-0/archer", "c3-2/cannon"]}"""
                .formatted(MY_MAP));
        assertThat(ev.path("report").path("scenarioId").asString()).isEqualTo("my-map");
        assertThat(ev.path("report").path("feasible").asBoolean()).isTrue();
        JsonNode sim = postJson("/api/simulate", """
                {"scenario": %s, "towers": ["c1-0/archer", "c3-2/cannon"]}""".formatted(MY_MAP));
        assertThat(sim.path("scenarioId").asString()).isEqualTo("my-map");
        assertThat(sim.path("result").path("wavesCompleted").asInt()).isBetween(0, 50);
    }

    @Test
    void catalogListsBuiltInScenariosAndPresets() throws Exception {
        mvc.perform(get("/api/scenarios")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", hasItem("xs-8x8")))
                .andExpect(jsonPath("$[*].id", hasItem("v09-two-routes-merge")))
                .andExpect(jsonPath("$[*].id", hasItem("v08-m-20x20")))
                .andExpect(jsonPath("$[0].id").value("xs-8x8"))   // smallest map first
                .andExpect(jsonPath("$[0].budget").value(300))
                .andExpect(jsonPath("$[0].maxTowers").value(4))
                .andExpect(jsonPath("$[0].rules").value("r1-0.2"));
        mvc.perform(get("/api/scenarios/v09-two-routes-merge")).andExpect(status().isOk())
                .andExpect(jsonPath("$.map.routes.length()").value(2))
                .andExpect(jsonPath("$.map.buildableCells").isNotEmpty())
                .andExpect(jsonPath("$.towerTypes[*].id", hasItem("ice")))
                .andExpect(jsonPath("$.rules.version").value("r1-0.2"));
        mvc.perform(get("/api/scenarios/nope")).andExpect(status().isNotFound());
        mvc.perform(get("/api/scenarios/..%2Fapplication")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/algorithms")).andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("AUTO"))
                .andExpect(jsonPath("$[1]").value("LATE_ACCEPTANCE"))
                .andExpect(jsonPath("$.length()").value(5));
        mvc.perform(get("/api/weights")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", hasItem("PROFILE_S1_S8")))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_S1_S3')].weights.S3_ANGLE").value(hasItem(1)))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_S1_S3')].weightsVersion").value(hasItem("w1")))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_REG')].weightsVersion").value(hasItem("w2")))
                .andExpect(jsonPath("$[?(@.name == 'PROFILE_REG')].weights.S4_WAVE_25").value(hasItem(22)));
        // the test environment has the Timefold Enterprise license, so score analysis is available
        mvc.perform(get("/api/info")).andExpect(status().isOk())
                .andExpect(jsonPath("$.scoreAnalysis").value(true));
    }

    @Test
    void evaluateExplainsEveryCriterionAndConstraint() throws Exception {
        JsonNode e = postJson("/api/evaluate", """
                {"scenarioId": "xs-8x8", "weights": "PROFILE_S1_S8", "towers": %s}""".formatted(XS_LAYOUT));
        JsonNode report = e.path("report");
        assertThat(report.path("feasible").asBoolean()).isTrue();
        assertThat(report.path("weightPreset").asString()).isEqualTo("PROFILE_S1_S8");
        assertThat(report.path("towers")).hasSize(2);
        assertThat(report.path("criteria")).hasSize(8);
        // criteria points add up to the soft score; Timefold's per-constraint soft scores add up to it as well
        long criteriaSum = 0;
        for (JsonNode c : report.path("criteria")) {
            criteriaSum += c.path("points").asLong();
        }
        long constraintSum = 0;
        Map<String, JsonNode> byName = new HashMap<>();
        for (JsonNode c : e.path("constraints")) {
            constraintSum += c.path("soft").asLong();
            byName.put(c.path("constraint").asString(), c);
        }
        assertThat(criteriaSum).isEqualTo(report.path("softScore").asLong());
        assertThat(constraintSum).isEqualTo(report.path("softScore").asLong());
        assertThat(byName.get("Pair synergy (S8)").path("matchCount").asInt()).isLessThanOrEqualTo(1);
        // the S1 constraint has one match per built tower, each naming its slot
        JsonNode s1 = byName.values().stream().filter(c -> c.path("constraint").asString().contains("S1"))
                .findFirst().orElseThrow();
        assertThat(s1.path("matchCount").asInt()).isEqualTo(2);
        assertThat(s1.path("matches").get(0).path("facts").get(0).asString()).contains("/cannon");
    }

    @Test
    void evaluateShowsHardViolationsInsteadOfRejecting() throws Exception {
        JsonNode e = postJson("/api/evaluate", """
                {"scenarioId": "xs-8x8", "weights": "S1",
                 "towers": ["c4-2/cannon", "c4-2/archer", "c3-5/cannon", "c0-0/cannon"]}""");
        assertThat(e.path("report").path("feasible").asBoolean()).isFalse();
        long hard = 0;
        int hardMatches = 0;
        for (JsonNode c : e.path("constraints")) {
            hard += c.path("hard").asLong();
            if (c.path("hard").asLong() != 0) {
                hardMatches += c.path("matchCount").asInt();
            }
        }
        assertThat(hard).isNegative().isEqualTo(e.path("report").path("hardScore").asLong());
        assertThat(hardMatches).isGreaterThanOrEqualTo(2);   // a collision (two towers on c4-2) and the budget
        mvc.perform(post("/api/evaluate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"towers\": [\"c1-1/cannon\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("unknown tower option 'c1-1/cannon'")));
        mvc.perform(post("/api/evaluate").contentType(MediaType.APPLICATION_JSON).content("""
                        {"scenarioId": "xs-8x8", "towers": ["c0-0/archer", "c4-2/archer", "c3-5/archer",
                         "c5-5/archer", "c0-4/archer"]}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("maxTowers")));
    }

    @Test
    void simulateRunsTheDeterministicBattle() throws Exception {
        String body = """
                {"scenarioId": "xs-8x8", "towers": %s}""".formatted(XS_LAYOUT);
        JsonNode a = postJson("/api/simulate", body);
        JsonNode b = postJson("/api/simulate", body);
        assertThat(a.path("result").path("mode").asString()).isEqualTo("FULL_BATTLE");
        assertThat(a.path("result").path("wavesCompleted").asInt()).isBetween(0, 50);
        assertThat(a.path("result")).isEqualTo(b.path("result"));   // deterministic
        assertThat(a.path("representativeWaves")).hasSize(4);
        assertThat(a.path("replay").isNull()).isTrue();

        JsonNode w = postJson("/api/simulate", """
                {"scenarioId": "xs-8x8", "towers": %s, "wave": 10, "events": true}""".formatted(XS_LAYOUT));
        assertThat(w.path("result").path("mode").asString()).isEqualTo("INDEPENDENT_WAVE");
        assertThat(w.path("replay").path("schema").asString()).isEqualTo("td-replay/1");
        assertThat(w.path("replay").path("events")).isNotEmpty();
        assertThat(w.path("replay").path("eventChecksum").asString()).hasSize(64);
        assertThat(w.path("result").path("events")).isEmpty();   // events only once, in the replay

        mvc.perform(post("/api/simulate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"towers\": [\"c4-2/cannon\", \"c4-2/archer\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("two towers on cell c4-2")));
        mvc.perform(post("/api/simulate").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"towers\": [], \"wave\": 51}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void towerLimitsAreAHardRuleInEvaluateJobsAndSimulate() throws Exception {
        String two = "[\"c2-3/cannon\", \"c4-3/cannon\"]";
        JsonNode ev = postJson("/api/evaluate", """
                {"scenarioId": "xs-8x8", "weights": "PROFILE_S1_S8", "towers": %s, "towerLimits": {"cannon": 1}}"""
                .formatted(two));
        assertThat(ev.path("report").path("hardScore").asLong()).isNegative();
        assertThat(ev.path("constraints").findValuesAsString("constraint")).contains("Tower type limit");
        mvc.perform(post("/api/simulate").contentType(MediaType.APPLICATION_JSON).content("""
                        {"scenarioId": "xs-8x8", "towers": %s, "towerLimits": {"cannon": 1}}""".formatted(two)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("tower type limits")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content("""
                        {"scenarioId": "xs-8x8", "towerLimits": {"laser": 1}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(containsString("unknown tower type")));
        String id = JSON.readTree(mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"weights\": \"PROFILE_S1_S8\", "
                                + "\"spentLimitSeconds\": 2, \"towerLimits\": {\"cannon\": 0}}"))
                .andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).path("jobId").asString();
        long end = System.nanoTime() + Duration.ofSeconds(120).toNanos();
        String phase = "";
        while (!phase.equals("DONE") && System.nanoTime() < end) {
            Thread.sleep(100);
            phase = JSON.readTree(mvc.perform(get("/api/jobs/" + id)).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8)).path("phase").asString();
        }
        assertThat(phase).isEqualTo("DONE");
        JsonNode best = JSON.readTree(mvc.perform(get("/api/jobs/" + id + "/solution")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(best.path("feasible").asBoolean()).isTrue();
        assertThat(best.path("towers").findValuesAsString("towerType")).isNotEmpty().doesNotContain("cannon");
    }

    @Test
    void jobAnalysisExplainsTheBestSolution() throws Exception {
        String id = JSON.readTree(mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"weights\": \"S1\", \"spentLimitSeconds\": 1}"))
                .andExpect(status().isAccepted()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8)).path("jobId").asString();
        long end = System.nanoTime() + Duration.ofSeconds(120).toNanos();
        String phase = "";
        while (!phase.equals("DONE") && System.nanoTime() < end) {
            Thread.sleep(100);
            phase = JSON.readTree(mvc.perform(get("/api/jobs/" + id)).andReturn().getResponse()
                    .getContentAsString(StandardCharsets.UTF_8)).path("phase").asString();
        }
        assertThat(phase).isEqualTo("DONE");
        mvc.perform(get("/api/jobs/" + id + "/analysis")).andExpect(status().isOk())
                .andExpect(jsonPath("$.report.score").value("0hard/47soft"))
                .andExpect(jsonPath("$.constraints[?(@.soft == 47)]").exists());
        mvc.perform(get("/api/jobs/unknown/analysis")).andExpect(status().isNotFound());
    }
}
