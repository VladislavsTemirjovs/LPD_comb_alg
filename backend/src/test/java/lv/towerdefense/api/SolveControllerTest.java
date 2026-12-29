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
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * C1 — the asynchronous job API against the real Spring context and Timefold {@code SolverManager}: start, poll,
 * read the best solution, stop a running job, and the error contract.
 */
@SpringBootTest(properties = "td.jobs.min-evaluated-moves=" + SolveControllerTest.MIN_MOVES)
@AutoConfigureMockMvc
class SolveControllerTest {

    /**
     * Jobs in tests stop on their time limits only after this many evaluated moves (see
     * {@code SolveJobService#minEvaluatedMoves}), so the exact optima asserted below do not depend on CPU
     * speed or load: a loaded machine just runs longer. Unloaded, xs-8x8 evaluates this in well under 1 s.
     */
    static final String MIN_MOVES = "20000";

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Set<String> FINAL = Set.of("DONE", "STOPPED", "FAILED");

    @Autowired
    private MockMvc mvc;

    private JsonNode start(String body) throws Exception {
        String r = mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isAccepted())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/jobs/")))
                .andExpect(jsonPath("$.phase").exists())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JSON.readTree(r);
    }

    private JsonNode jobStatus(String id) throws Exception {
        return JSON.readTree(mvc.perform(get("/api/jobs/" + id)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    /** Polls every 100 ms until {@code until} holds or the timeout passes; returns the last status. */
    private JsonNode poll(String id, Duration timeout, java.util.function.Predicate<JsonNode> until) throws Exception {
        long end = System.nanoTime() + timeout.toNanos();
        JsonNode s = jobStatus(id);
        while (!until.test(s) && System.nanoTime() < end) {
            Thread.sleep(100);
            s = jobStatus(id);
        }
        return s;
    }

    @Test
    void jobRunsToItsTimeLimitAndServesTheBestSolution() throws Exception {
        JsonNode s = start("""
                {"scenarioId": "xs-8x8", "weights": "S1", "spentLimitSeconds": 2, "unimprovedSpentLimitSeconds": 2}""");
        String id = s.path("jobId").asString();
        assertThat(s.path("weights").asString()).isEqualTo("S1");
        // no algorithm given = AUTO: 8x8 = 64 cells <= 400, so Tabu Search (Q-D2-1)
        assertThat(s.path("algorithm").asString()).isEqualTo("TABU_SEARCH");
        assertThat(s.path("spentLimitSeconds").asInt()).isEqualTo(2);
        JsonNode done = poll(id, Duration.ofSeconds(120), j -> FINAL.contains(j.path("phase").asString()));
        assertThat(done.path("phase").asString()).isEqualTo("DONE");
        assertThat(done.path("solverStatus").asString()).isEqualTo("NOT_SOLVING");
        assertThat(done.path("feasible").asBoolean()).isTrue();
        // S1 alone: XS exact optimum 47 (exhaustive), reached well within 2 s
        assertThat(done.path("bestScore").asString()).isEqualTo("0hard/47soft");
        assertThat(done.path("bestUpdates").asInt()).isPositive();
        assertThat(done.path("moveEvaluationCount").asLong()).isPositive();
        assertThat(done.path("solvingMillis").asLong()).isBetween(1_000L, 10_000L);
        assertThat(done.path("endedAt").isNull()).isFalse();
        mvc.perform(get("/api/jobs/" + id + "/solution")).andExpect(status().isOk())
                .andExpect(jsonPath("$.score").value("0hard/47soft"))
                .andExpect(jsonPath("$.feasible").value(true))
                .andExpect(jsonPath("$.towers").isNotEmpty())
                .andExpect(jsonPath("$.criteria[0].criterion").value("S1_COVERAGE"));
        mvc.perform(get("/api/jobs")).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.jobId == '" + id + "')]").exists());
    }

    @Test
    void stopEndsARunningJobLongBeforeItsLimitAndKeepsTheBestSolution() throws Exception {
        String id = start("""
                {"scenarioId": "xs-8x8", "weights": "PROFILE_S1_S7", "spentLimitSeconds": 120,
                 "unimprovedSpentLimitSeconds": 120}""").path("jobId").asString();
        JsonNode solving = poll(id, Duration.ofSeconds(60),
                j -> j.path("phase").asString().equals("SOLVING") && j.path("bestUpdates").asInt() > 0);
        assertThat(solving.path("phase").asString()).isEqualTo("SOLVING");
        assertThat(solving.path("solverStatus").asString()).isEqualTo("SOLVING_ACTIVE");
        Thread.sleep(500);
        long asked = System.nanoTime();
        mvc.perform(post("/api/jobs/" + id + "/stop")).andExpect(status().isAccepted());
        JsonNode stopped = poll(id, Duration.ofSeconds(15), j -> FINAL.contains(j.path("phase").asString()));
        long tookMillis = (System.nanoTime() - asked) / 1_000_000;
        assertThat(stopped.path("phase").asString()).isEqualTo("STOPPED");
        assertThat(stopped.path("solverStatus").asString()).isEqualTo("NOT_SOLVING");
        assertThat(tookMillis).isLessThan(10_000);
        assertThat(stopped.path("solvingMillis").asLong()).isLessThan(60_000);
        assertThat(stopped.path("feasible").asBoolean()).isTrue();
        mvc.perform(get("/api/jobs/" + id + "/solution")).andExpect(status().isOk())
                .andExpect(jsonPath("$.feasible").value(true))
                .andExpect(jsonPath("$.weightPreset").value("PROFILE_S1_S7"));
        // stopping again is harmless
        mvc.perform(post("/api/jobs/" + id + "/stop")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.phase").value("STOPPED"));
    }

    @Test
    void inlineScenarioIsAccepted() throws Exception {
        String xs;
        try (var in = getClass().getClassLoader().getResourceAsStream("scenarios/xs-8x8.json")) {
            xs = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        String id = start("{\"scenario\": " + xs + ", \"weights\": \"S6\", \"spentLimitSeconds\": 1}")
                .path("jobId").asString();
        JsonNode done = poll(id, Duration.ofSeconds(120), j -> FINAL.contains(j.path("phase").asString()));
        assertThat(done.path("phase").asString()).isEqualTo("DONE");
        assertThat(done.path("scenarioId").asString()).isEqualTo("xs-8x8");
        assertThat(done.path("bestScore").asString()).isEqualTo("0hard/23soft");   // S6 exact optimum
    }

    @Test
    void settingsOverrideBudgetTowerCountTargetingAndAlgorithm() throws Exception {
        JsonNode s = start("""
                {"scenarioId": "xs-8x8", "weights": "S1", "algorithm": "tabu_search", "budget": 150, "maxTowers": 3,
                 "targeting": {"cannon": "STRONGEST"}, "spentLimitSeconds": 2, "unimprovedSpentLimitSeconds": 2}""");
        assertThat(s.path("algorithm").asString()).isEqualTo("TABU_SEARCH");
        assertThat(s.path("budget").asInt()).isEqualTo(150);
        assertThat(s.path("maxTowers").asInt()).isEqualTo(3);
        String id = s.path("jobId").asString();
        JsonNode done = poll(id, Duration.ofSeconds(120), j -> FINAL.contains(j.path("phase").asString()));
        assertThat(done.path("phase").asString()).isEqualTo("DONE");
        assertThat(done.path("feasible").asBoolean()).isTrue();
        JsonNode sol = JSON.readTree(mvc.perform(get("/api/jobs/" + id + "/solution")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
        assertThat(sol.path("budget").asInt()).isEqualTo(150);
        assertThat(sol.path("maxTowers").asInt()).isEqualTo(3);
        assertThat(sol.path("totalPrice").asInt()).isLessThanOrEqualTo(150);
        assertThat(sol.path("towers").size()).isLessThanOrEqualTo(3);
        // a smaller budget cannot beat the S1 optimum of the full budget (47)
        assertThat(sol.path("softScore").asLong()).isPositive().isLessThanOrEqualTo(47);

        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"algorithm\": \"GENETIC\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("SIMULATED_ANNEALING")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"targeting\": {\"laser\": \"FIRST\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("laser")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"budget\": -1}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"maxTowers\": 0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void withoutWeightsAndAlgorithmTheJobUsesTheCalibratedProfileAndTheMapSizeRule() throws Exception {
        JsonNode s = start("""
                {"scenarioId": "xs-8x8", "algorithm": "auto", "spentLimitSeconds": 1, "unimprovedSpentLimitSeconds": 1}""");
        assertThat(s.path("weights").asString()).isEqualTo("PROFILE_REG");
        assertThat(s.path("algorithm").asString()).isEqualTo("TABU_SEARCH");
        JsonNode done = poll(s.path("jobId").asString(), Duration.ofSeconds(120),
                j -> FINAL.contains(j.path("phase").asString()));
        assertThat(done.path("phase").asString()).isEqualTo("DONE");
        assertThat(done.path("feasible").asBoolean()).isTrue();
    }

    @Test
    void badRequestsAreRejectedWithReasons() throws Exception {
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value(
                        org.hamcrest.Matchers.containsString("exactly one of scenarioId or scenario")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"weights\": \"NOPE\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("PROFILE_S1_S8")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"../../application\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"xs-8x8\", \"spentLimitSeconds\": 0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("spentLimitSeconds")));
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenario\": {\"schemaVersion\": 2, \"id\": \"bad\", \"name\": \"b\", \"rules\": \"r1-0.2\","
                                + " \"map\": {\"width\": 3, \"height\": 3, \"routes\": [], \"obstacles\": []},"
                                + " \"budget\": -1, \"maxTowers\": 1}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").exists());
        mvc.perform(post("/api/jobs").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenarioId\": \"no-such-scenario\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("not found")));
        mvc.perform(get("/api/jobs/no-such-job")).andExpect(status().isNotFound());
        mvc.perform(post("/api/jobs/no-such-job/stop")).andExpect(status().isNotFound());
        mvc.perform(get("/api/jobs/no-such-job/solution")).andExpect(status().isNotFound());
    }
}
