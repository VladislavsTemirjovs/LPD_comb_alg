package lv.towerdefense.bench;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.scenario.ScenarioFile;
import lv.towerdefense.scenario.ScenarioLoader;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * D1 — deterministic generator of the versioned benchmark dataset (XS…XL). One {@link SplittableRandom} per
 * (size class, seed) makes every file reproducible byte for byte.
 * <p>
 * Map: the base lies on the right edge (middle half). Each route starts on the left, top or bottom edge and visits
 * {@code waypoints} random inner cells before the base; consecutive points are joined by an L-shaped 4-connected
 * segment (horizontal or vertical first, at random). A route never repeats one of its own cells (validator rule);
 * routes may cross and merge. Obstacles are a random share of the remaining cells. Buildable cells are derived by
 * the loader (all non-route, non-obstacle cells). Rules, tower and enemy stats come from the frozen catalog
 * {@value #RULES}; targeting is the catalog default; enemies are assigned to routes round robin.
 * <p>
 * Size class parameters are PROPOSED (decision list item 9 leaves XS–XL sizes, buildable counts and budgets open).
 * d1-gen-2: L and XL have no waypoints (route ≈ one map width). With 3–4 waypoints (d1-gen-1) their routes were
 * 70–133 cells long and every instance survived all 50 waves even at budget 300 (EXP-22); difficulty follows the
 * time enemies spend in range, i.e. route length, not the map size. XS/S/M are unchanged byte for byte.
 * Budgets follow rule D1-1 (the largest budget, step 50, at which at least 2 of 5 instances lose a reference
 * battle): L keeps 600; XL 700 → 500 (at 550 only 1 of 5 loses).
 */
public final class ScenarioGenerator {

    public static final String VERSION = "d1-gen-2";
    public static final String RULES = "r1-0.2";
    public static final String MANIFEST_SCHEMA = "td-dataset/1";

    /** One instance size. {@code budget} binds before {@code maxTowers} (towers cost 50–100). */
    public record SizeClass(String name, int width, int height, int routes, int waypoints, double obstacleRate,
                            int maxTowers, int budget) {
    }

    public static final List<SizeClass> CLASSES = List.of(
            new SizeClass("xs", 8, 8, 1, 2, 0.00, 4, 300),
            new SizeClass("s", 12, 12, 2, 2, 0.05, 6, 400),
            new SizeClass("m", 16, 16, 2, 3, 0.08, 8, 500),
            new SizeClass("l", 24, 24, 3, 0, 0.08, 10, 600),
            new SizeClass("xl", 32, 32, 3, 0, 0.10, 12, 500));

    /** Seeds per class and their role (D3: tune on train, choose on validation, report once on test). */
    public static final Map<Integer, String> SPLIT = splits();

    private static Map<Integer, String> splits() {
        Map<Integer, String> m = new LinkedHashMap<>();
        m.put(1, "train");
        m.put(2, "train");
        m.put(3, "validation");
        m.put(4, "test");
        m.put(5, "test");
        return m;
    }

    /**
     * D6 extension of the same family (same generator, classes and rules; instances in {@code datasets/d6}): more
     * training maps for the weight regression and a fresh test set never seen by any calibration (the d1 test seeds
     * 4–5 were already reported once in D3, so D6 uses them for validation only).
     */
    public static final Map<Integer, String> EXTENSION = extension();

    private static Map<Integer, String> extension() {
        Map<Integer, String> m = new LinkedHashMap<>();
        for (int seed = 6; seed <= 8; seed++) {
            m.put(seed, "train-ext");
        }
        for (int seed = 11; seed <= 15; seed++) {
            m.put(seed, "test2");
        }
        return m;
    }

    /** Split label of a seed: d1 {@link #SPLIT}, else the D6 {@link #EXTENSION}, else "extra". */
    public static String split(int seed) {
        return SPLIT.getOrDefault(seed, EXTENSION.getOrDefault(seed, "extra"));
    }

    private static final JsonMapper JSON = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
    private static final int MAX_ATTEMPTS = 10_000;

    private ScenarioGenerator() {
    }

    public static String id(SizeClass c, int seed) {
        return "d1-" + c.name() + "-s" + seed;
    }

    /** The scenario file of one (class, seed); validated by the loader before it is returned. */
    public static ScenarioFile generate(SizeClass c, int seed) {
        // the seed stream also depends on the class, so "s1" of two classes are unrelated maps
        SplittableRandom rnd = new SplittableRandom(seed * 1_000_003L + c.name().hashCode());
        Position base = new Position(c.width() - 1, c.height() / 4 + rnd.nextInt(Math.max(1, c.height() / 2)));
        List<Route> routes = new ArrayList<>();
        Set<Position> spawns = new LinkedHashSet<>();
        for (int r = 0; r < c.routes(); r++) {
            routes.add(new Route("r" + (r + 1), route(c, base, spawns, rnd)));
        }
        Set<Position> path = new LinkedHashSet<>();
        routes.forEach(r -> path.addAll(r.cells()));
        List<Position> free = new ArrayList<>();
        for (int y = 0; y < c.height(); y++) {
            for (int x = 0; x < c.width(); x++) {
                Position p = new Position(x, y);
                if (!path.contains(p)) {
                    free.add(p);
                }
            }
        }
        int obstacles = (int) Math.round(c.obstacleRate() * free.size());
        List<Position> chosen = new ArrayList<>();
        for (int i = 0; i < obstacles; i++) {   // partial Fisher–Yates: deterministic sample without repeats
            int j = i + rnd.nextInt(free.size() - i);
            Position t = free.get(i);
            free.set(i, free.get(j));
            free.set(j, t);
            chosen.add(free.get(i));
        }
        chosen.sort((a, b) -> a.y() != b.y() ? Integer.compare(a.y(), b.y()) : Integer.compare(a.x(), b.x()));
        String name = c.name().toUpperCase() + " " + c.width() + "x" + c.height() + ", " + c.routes() + " route(s), seed "
                + seed + " (" + split(seed) + ")";
        ScenarioFile f = new ScenarioFile(2, id(c, seed), name, RULES, c.budget(), c.maxTowers(), null, null,
                new ScenarioFile.MapFile(c.width(), c.height(), chosen, routes, null), null);
        ScenarioLoader.load(new ByteArrayInputStream(bytes(f)));   // throws if a rule is broken
        return f;
    }

    private static List<Position> route(SizeClass c, Position base, Set<Position> spawns, SplittableRandom rnd) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            Position spawn = spawn(c, rnd);
            if (spawns.contains(spawn) || spawn.equals(base)) {
                continue;
            }
            List<Position> points = new ArrayList<>();
            points.add(spawn);
            for (int w = 0; w < c.waypoints(); w++) {
                points.add(new Position(1 + rnd.nextInt(c.width() - 2), 1 + rnd.nextInt(c.height() - 2)));
            }
            points.add(base);
            List<Position> cells = new ArrayList<>();
            cells.add(spawn);
            for (int i = 1; i < points.size(); i++) {
                segment(points.get(i - 1), points.get(i), rnd.nextBoolean(), cells);
            }
            if (new LinkedHashSet<>(cells).size() == cells.size() && cells.size() >= c.width()) {
                spawns.add(spawn);
                return cells;
            }
        }
        throw new IllegalStateException("no self-avoiding route found for class " + c.name());
    }

    /** A cell on the left, top or bottom edge (never the right edge, where the base is). */
    private static Position spawn(SizeClass c, SplittableRandom rnd) {
        return switch (rnd.nextInt(3)) {
            case 0 -> new Position(0, rnd.nextInt(c.height()));
            case 1 -> new Position(rnd.nextInt(c.width() - 1), 0);
            default -> new Position(rnd.nextInt(c.width() - 1), c.height() - 1);
        };
    }

    /** Appends the cells after {@code from} up to and including {@code to}, as an L (one bend). */
    private static void segment(Position from, Position to, boolean horizontalFirst, List<Position> out) {
        int x = from.x(), y = from.y();
        for (int leg = 0; leg < 2; leg++) {
            boolean horizontal = (leg == 0) == horizontalFirst;
            if (horizontal) {
                while (x != to.x()) {
                    x += Integer.signum(to.x() - x);
                    out.add(new Position(x, y));
                }
            } else {
                while (y != to.y()) {
                    y += Integer.signum(to.y() - y);
                    out.add(new Position(x, y));
                }
            }
        }
    }

    public static byte[] bytes(ScenarioFile f) {
        return JSON.writeValueAsString(f).getBytes(StandardCharsets.UTF_8);
    }

    public static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Writes every (class, seed) file of the d1 {@link #SPLIT} and {@code manifest.json} into {@code dir}. */
    public static List<Map<String, Object>> writeAll(Path dir) throws IOException {
        return writeAll(dir, SPLIT);
    }

    /** Writes every (class, seed) file of {@code seeds} (seed → split) and {@code manifest.json} into {@code dir}. */
    public static List<Map<String, Object>> writeAll(Path dir, Map<Integer, String> seeds) throws IOException {
        Files.createDirectories(dir);
        List<Map<String, Object>> entries = new ArrayList<>();
        for (SizeClass c : CLASSES) {
            for (var s : seeds.entrySet()) {
                ScenarioFile f = generate(c, s.getKey());
                byte[] b = bytes(f);
                Path file = dir.resolve(f.id() + ".json");
                Files.write(file, b);
                var sc = ScenarioLoader.load(new ByteArrayInputStream(b));
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("id", f.id());
                e.put("file", file.getFileName().toString());
                e.put("class", c.name());
                e.put("seed", s.getKey());
                e.put("split", s.getValue());
                e.put("width", c.width());
                e.put("height", c.height());
                e.put("routes", c.routes());
                e.put("pathCells", f.map().routes().stream().flatMap(r -> r.cells().stream()).distinct().count());
                e.put("routeLengths", f.map().routes().stream().map(r -> r.cells().size()).toList());
                e.put("obstacles", f.map().obstacles().size());
                e.put("buildableCells", sc.map().buildableCells().size());
                e.put("options", sc.map().buildableCells().size() * sc.towerTypes().size());
                e.put("budget", c.budget());
                e.put("maxTowers", c.maxTowers());
                e.put("sha256", sha256(b));
                entries.add(e);
            }
        }
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("schema", MANIFEST_SCHEMA);
        manifest.put("generator", VERSION);
        manifest.put("rules", RULES);
        manifest.put("classes", CLASSES);
        manifest.put("split", seeds);
        manifest.put("instances", entries);
        Files.writeString(dir.resolve("manifest.json"), JSON.writeValueAsString(manifest));
        return entries;
    }

    /** {@code ScenarioGenerator <outDir> [d6]}: the d1 set, or with {@code d6} the D6 {@link #EXTENSION} seeds. */
    public static void main(String[] args) throws IOException {
        Path dir = Path.of(args.length > 0 ? args[0] : "datasets/d1");
        boolean d6 = args.length > 1 && args[1].equals("d6");
        for (Map<String, Object> e : writeAll(dir, d6 ? EXTENSION : SPLIT)) {
            System.out.println(e);
        }
    }
}
