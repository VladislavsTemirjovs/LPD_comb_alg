package lv.towerdefense.domain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * B6v2 — versioned weight profiles, read from the classpath resources {@link #RESOURCES}. A profile is a named set of
 * normalised weights (ablation profiles S1–S3, S1–S5, S1–S7, S1–S8, decision 26). Every file carries its own
 * {@code version}; a new weight set is a new file, never an edit of an old one, so every result can name the exact
 * weights it used ({@code SolutionReport.weightsVersion} = the version of the file that defines the profile).
 * {@code weights-v1.json} (w1) holds the ablation profiles, {@code weights-v2.json} (w2, D6-3) the profile
 * PROFILE_REG fitted from data in D6. A profile name may be defined in one file only.
 * <p>
 * Validation: schema {@code td-weights/1}, normalisation {@link EvaluationWeights#NORMALIZATION_VERSION}, known
 * criteria only, non-negative integers, no legacy criterion, at least one positive weight per profile.
 */
public final class WeightProfiles {

    /** The weight files, oldest first. */
    public static final List<String> RESOURCES = List.of("weights/weights-v1.json", "weights/weights-v2.json");
    public static final String SCHEMA = "td-weights/1";

    private static volatile WeightProfiles loaded;

    private final String version;
    private final String status;
    private final Map<String, Map<Criterion, Integer>> profiles;
    private final Map<String, String> versions;
    private final List<WeightProfiles> files;

    private WeightProfiles(String version, String status, Map<String, Map<Criterion, Integer>> profiles,
                           Map<String, String> versions, List<WeightProfiles> files) {
        this.version = version;
        this.status = status;
        this.profiles = profiles;
        this.versions = versions;
        this.files = files;
    }

    /** All profiles of {@link #RESOURCES}, loaded once. */
    public static WeightProfiles get() {
        WeightProfiles p = loaded;
        if (p == null) {
            List<WeightProfiles> files = new java.util.ArrayList<>();
            for (String resource : RESOURCES) {
                try (InputStream in = WeightProfiles.class.getClassLoader().getResourceAsStream(resource)) {
                    if (in == null) {
                        throw new IllegalStateException("missing classpath resource " + resource);
                    }
                    files.add(parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)));
                } catch (IOException e) {
                    throw new IllegalStateException("cannot read " + resource, e);
                }
            }
            p = merge(files);
            loaded = p;
        }
        return p;
    }

    /**
     * The profiles of several parsed files; each profile keeps the version of its own file.
     *
     * @throws IllegalArgumentException if two files define the same profile name
     */
    public static WeightProfiles merge(List<WeightProfiles> files) {
        Map<String, Map<Criterion, Integer>> all = new LinkedHashMap<>();
        Map<String, String> versions = new LinkedHashMap<>();
        for (WeightProfiles f : files) {
            for (var e : f.profiles().entrySet()) {
                if (all.putIfAbsent(e.getKey(), e.getValue()) != null) {
                    throw new IllegalArgumentException("profile " + e.getKey() + " is defined in weights "
                            + versions.get(e.getKey()) + " and " + f.version());
                }
                versions.put(e.getKey(), f.version());
            }
        }
        WeightProfiles last = files.get(files.size() - 1);
        return new WeightProfiles(last.version(), last.status(), Collections.unmodifiableMap(all),
                Collections.unmodifiableMap(versions), List.copyOf(files));
    }

    /** @throws IllegalArgumentException for a file that breaks the rules in the class comment */
    public static WeightProfiles parse(String json) {
        JsonNode root = JsonMapper.builder().build().readTree(json);
        if (!SCHEMA.equals(root.path("schema").asString(null))) {
            throw new IllegalArgumentException("weights file: schema must be " + SCHEMA);
        }
        String version = root.path("version").asString(null);
        if (version == null || version.isBlank()) {
            throw new IllegalArgumentException("weights file: version is required");
        }
        if (!EvaluationWeights.NORMALIZATION_VERSION.equals(root.path("normalization").asString(null))) {
            throw new IllegalArgumentException("weights file: normalization must be "
                    + EvaluationWeights.NORMALIZATION_VERSION);
        }
        Map<String, Map<Criterion, Integer>> out = new LinkedHashMap<>();
        JsonNode ps = root.path("profiles");
        if (!ps.isObject() || ps.isEmpty()) {
            throw new IllegalArgumentException("weights file: profiles must be a non-empty object");
        }
        for (Map.Entry<String, JsonNode> e : ps.properties()) {
            Map<Criterion, Integer> w = new EnumMap<>(Criterion.class);
            for (Map.Entry<String, JsonNode> c : e.getValue().properties()) {
                Criterion crit;
                try {
                    crit = Criterion.valueOf(c.getKey());
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("profile " + e.getKey() + ": unknown criterion " + c.getKey());
                }
                if (crit.isLegacy()) {
                    throw new IllegalArgumentException("profile " + e.getKey() + ": legacy criterion " + crit
                            + " is not part of the S1–S8 model");
                }
                if (!c.getValue().isIntegralNumber() || c.getValue().asInt() < 0) {
                    throw new IllegalArgumentException("profile " + e.getKey() + ": weight of " + crit
                            + " must be a non-negative integer");
                }
                w.put(crit, c.getValue().asInt());
            }
            if (w.values().stream().mapToInt(Integer::intValue).sum() == 0) {
                throw new IllegalArgumentException("profile " + e.getKey() + ": at least one weight must be > 0");
            }
            out.put(e.getKey(), Collections.unmodifiableMap(w));
        }
        Map<String, String> versions = new LinkedHashMap<>();
        out.keySet().forEach(k -> versions.put(k, version));
        return new WeightProfiles(version, root.path("status").asString(""), Collections.unmodifiableMap(out),
                Collections.unmodifiableMap(versions), List.of());
    }

    /** Version of this file; for the merged set of {@link #get()}, the newest file's version. */
    public String version() {
        return version;
    }

    /** Version of the file that defines profile {@code name}, or {@code null} for an unknown name. */
    public String versionOf(String name) {
        return versions.get(name);
    }

    /** The parsed files of the merged set (oldest first); empty for a single parsed file. */
    public List<WeightProfiles> files() {
        return files;
    }

    public String status() {
        return status;
    }

    public Map<String, Map<Criterion, Integer>> profiles() {
        return profiles;
    }
}
