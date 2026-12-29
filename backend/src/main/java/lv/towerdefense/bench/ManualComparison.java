package lv.towerdefense.bench;

import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.scenario.ScenarioLoader;
import lv.towerdefense.simulation.BattleResult;
import lv.towerdefense.simulation.BattleSimulator;
import lv.towerdefense.solver.DefensePlanFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * P1-I2 — manual layouts against Timefold on the same instance, budget, maxTowers and targeting. Input: a JSON file
 * {@code {"schema": "td-manual/1", "layouts": [{"scenario": <file path or built-in id>, "author": "...",
 * "towers": ["c5-3/cannon", ...], "note": "...", "budget": 500, "maxTowers": 4, "targeting": {"archer": "FIRST"}}]}}
 * (budget, maxTowers, targeting optional: the settings the layout was made with) — the option ids are what the UI's manual tab shows and copies.
 * For every manual layout: hard feasibility, soft score under each weight profile, and the independent 50-wave battle.
 * For every distinct instance: Timefold runs (TS, CH start, {@code --seeds}, move limit per class like D6d) under each
 * profile, and optionally the battle oracle (hill climbing on the battle itself, {@link BattleOracle}) as a reference
 * for the best layout that is known. One CSV row per layout and profile; a summary per manual layout on stdout.
 * <p>
 * Manual layouts are never invented by this tool: the file holds layouts made by people in the UI.
 * <p>
 * Arguments: {@code --manual layouts.json --out f.csv [--weights PROFILE_REG,PROFILE_S1_S8] [--seeds 0,1,2,3,4]
 * [--limit xs=250000,s=850000,m=1100000,l=1500000,xl=1500000] [--oracle 0]}.
 */
public final class ManualComparison {

    public static final String SCHEMA = "td-manual/1";
    public static final String HEADER = "instance,author,source,seed,weights,soft,feasible,towers,price,budget,waves,"
            + "baseHp,killed,leaked,layout";

    private ManualComparison() {
    }

    /** budget / maxTowers / targeting: the UI settings the layout was made with ({@code null} = scenario's). */
    public record ManualLayout(String scenario, String author, List<String> towers, String note, Integer budget,
                               Integer maxTowers, Map<String, TargetPriority> targeting) {
        /** Instance key: the same scenario with other overrides is another instance. */
        String key() {
            return scenario + "|" + budget + "|" + maxTowers + "|" + (targeting == null ? "" : targeting);
        }
    }

    public record Row(String instance, String author, String source, long seed, String weights, long soft,
                      boolean feasible, List<TowerOption> layout, int price, int budget, BattleResult battle) {
        String csv() {
            return String.join(",", instance, author.replace(',', ' '), source, Long.toString(seed), weights,
                    Long.toString(soft), Boolean.toString(feasible), Integer.toString(layout.size()),
                    Integer.toString(price), Integer.toString(budget), Integer.toString(battle.wavesCompleted()),
                    Integer.toString(battle.baseHpRemaining()), Integer.toString(battle.enemiesKilled()),
                    Integer.toString(battle.enemiesLeaked()),
                    layout.stream().map(TowerOption::getId).collect(Collectors.joining(";")));
        }
    }

    public static List<ManualLayout> read(Path file) throws IOException {
        JsonNode root = JsonMapper.builder().build().readTree(Files.readString(file));
        if (!SCHEMA.equals(root.path("schema").asString(""))) {
            throw new IllegalArgumentException("schema must be " + SCHEMA);
        }
        List<ManualLayout> out = new ArrayList<>();
        for (JsonNode n : root.path("layouts")) {
            List<String> towers = new ArrayList<>();
            n.path("towers").forEach(t -> towers.add(t.asString()));
            String scenario = n.path("scenario").asString("");
            if (scenario.isBlank()) {
                throw new IllegalArgumentException("layout without scenario");
            }
            if (n.hasNonNull("towerLimits") && !n.get("towerLimits").isEmpty()) {
                // the Timefold reference runs (BenchmarkRunner) have no tower type limits, so the comparison would
                // not be on equal terms
                throw new IllegalArgumentException("towerLimits are not supported by ManualComparison yet");
            }
            Map<String, TargetPriority> targeting = new java.util.TreeMap<>();
            n.path("targeting").properties().forEach(e -> targeting.put(e.getKey(),
                    TargetPriority.valueOf(e.getValue().asString())));
            out.add(new ManualLayout(scenario, n.path("author").asString("?"), List.copyOf(towers),
                    n.path("note").asString(""), n.hasNonNull("budget") ? n.get("budget").asInt() : null,
                    n.hasNonNull("maxTowers") ? n.get("maxTowers").asInt() : null,
                    targeting.isEmpty() ? null : targeting));
        }
        return out;
    }

    /** A scenario file (relative to {@code base}) or a built-in scenario id. */
    public static Scenario scenario(String ref, Path base) throws IOException {
        Path p = base.resolve(ref);
        if (Files.isRegularFile(p)) {
            return InstanceProfiler.load(p);
        }
        return ScenarioLoader.loadFromClasspath("scenarios/" + ref + ".json");
    }

    /** Evaluates one layout (option ids) of {@code sc} under {@code weights}: soft score, feasibility and battle. */
    public static Row evaluate(Scenario sc, String author, String source, long seed, String weightsName,
                               List<String> ids) {
        DefensePlan plan = DefensePlanFactory.fromScenario(sc, BenchmarkRunner.weights(weightsName));
        Map<String, TowerOption> byId = new LinkedHashMap<>();
        plan.getTowerOptions().forEach(o -> byId.put(o.getId(), o));
        List<TowerOption> layout = new ArrayList<>();
        for (String id : ids) {
            TowerOption o = byId.get(id);
            if (o == null || o.isEmpty()) {
                throw new IllegalArgumentException("unknown tower option '" + id + "' in " + sc.id());
            }
            layout.add(o);
        }
        boolean feasible = LayoutSampler.feasible(sc, layout);
        long soft = Long.MIN_VALUE;
        if (layout.size() <= plan.getPlacements().size()) {
            LayoutSampler.setLayout(plan, layout);
            soft = InitialSolutions.softScore(plan);
        }
        int price = layout.stream().mapToInt(TowerOption::getPrice).sum();
        BattleResult battle = new BattleSimulator(sc, layout).runFullBattle(false);
        return new Row(sc.id(), author, source, seed, weightsName, soft, feasible, layout, price, sc.budget(), battle);
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = new LinkedHashMap<>();
        for (int i = 0; i + 1 < args.length; i += 2) {
            opt.put(args[i].replaceFirst("^--", ""), args[i + 1]);
        }
        Path manualFile = Path.of(opt.getOrDefault("manual", "benchmarks/p1/manual-layouts.json"));
        Path out = Path.of(opt.getOrDefault("out", "benchmarks/p1/p1i2-manual.csv"));
        List<String> weights = List.of(opt.getOrDefault("weights", "PROFILE_REG,PROFILE_S1_S8").split(","));
        List<Long> seeds = List.of(opt.getOrDefault("seeds", "0,1,2,3,4").split(",")).stream()
                .map(Long::parseLong).toList();
        Map<String, Long> limits = new LinkedHashMap<>();
        for (String kv : opt.getOrDefault("limit", "xs=250000,s=850000,m=1100000,l=1500000,xl=1500000").split(",")) {
            String[] p = kv.split("=");
            limits.put(p[0], Long.parseLong(p[1]));
        }
        int oracleRestarts = Integer.parseInt(opt.getOrDefault("oracle", "0"));
        List<ManualLayout> manual = read(manualFile);
        if (manual.isEmpty()) {
            System.out.println("no manual layouts in " + manualFile + " — add layouts made in the UI (manual tab)");
            return;
        }
        Path base = manualFile.toAbsolutePath().getParent();
        Map<String, Scenario> scenarios = new LinkedHashMap<>();
        for (ManualLayout m : manual) {
            if (!scenarios.containsKey(m.key())) {
                scenarios.put(m.key(), lv.towerdefense.api.ScenarioCatalog.withOverrides(scenario(m.scenario(), base),
                        m.budget(), m.maxTowers(), m.targeting()));
            }
        }
        List<Row> rows = new ArrayList<>();
        for (ManualLayout m : manual) {
            for (String w : weights) {
                rows.add(evaluate(scenarios.get(m.key()), m.author(), "manual", 0, w, m.towers()));
            }
        }
        for (Scenario sc : scenarios.values()) {
            String[] parts = sc.id().split("-");
            String clazz = parts.length >= 3 && parts[0].equals("d1") ? parts[1] : "other";
            long limit = limits.getOrDefault(clazz, limits.getOrDefault("m", 1_100_000L));
            for (String w : weights) {
                for (long seed : seeds) {
                    var r = new BenchmarkRunner.Run("p1i2", w, BenchmarkRunner.weights(w), "moves", limit,
                            "TABU_SEARCH", "CH", seed);
                    var o = BenchmarkRunner.run(sc, r);
                    rows.add(new Row(sc.id(), "timefold", "solver-TS", seed, w, o.soft(), o.hard() == 0, o.layout(),
                            o.price(), sc.budget(), o.battle()));
                }
            }
            if (oracleRestarts > 0) {
                var res = BattleOracle.search(sc, oracleRestarts, 42, List.of());
                rows.add(evaluate(sc, "oracle", "battle-oracle", 42, weights.getFirst(),
                        res.layout().stream().map(TowerOption::getId).toList()));
            }
        }
        Files.createDirectories(out.toAbsolutePath().getParent());
        try (PrintWriter pw = new PrintWriter(Files.newBufferedWriter(out, StandardCharsets.UTF_8))) {
            pw.println(HEADER);
            rows.forEach(r -> pw.println(r.csv()));
        }
        for (ManualLayout m : manual) {
            Scenario sc = scenarios.get(m.key());
            for (String w : weights) {
                Row man = rows.stream().filter(r -> r.source().equals("manual") && r.instance().equals(sc.id())
                        && r.author().equals(m.author()) && r.weights().equals(w)
                        && r.layout().stream().map(TowerOption::getId).toList().equals(m.towers()))
                        .findFirst().orElseThrow();
                List<Row> sol = rows.stream().filter(r -> r.source().equals("solver-TS")
                        && r.instance().equals(sc.id()) && r.weights().equals(w)).toList();
                double meanWaves = sol.stream().mapToInt(r -> r.battle().wavesCompleted()).average().orElse(0);
                long atLeast = sol.stream().filter(r -> r.battle().wavesCompleted() >= man.battle().wavesCompleted())
                        .count();
                long higherSoft = sol.stream().filter(r -> r.soft() > man.soft()).count();
                System.out.printf(Locale.ROOT, "%s %s %s: manual %d waves (soft %d, feasible %s) | Timefold %.1f waves"
                                + " [%d..%d], %d/%d runs >= manual, %d/%d runs with higher soft%n", sc.id(), m.author(),
                        w, man.battle().wavesCompleted(), man.soft(), man.feasible(), meanWaves,
                        sol.stream().mapToInt(r -> r.battle().wavesCompleted()).min().orElse(0),
                        sol.stream().mapToInt(r -> r.battle().wavesCompleted()).max().orElse(0), atLeast, sol.size(),
                        higherSoft, sol.size());
            }
        }
    }
}
