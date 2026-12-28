package lv.towerdefense.domain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * B6v2 — versioned weight profiles, read from the classpath resource {@value #RESOURCE}. A profile is a named set of
 * normalised weights (ablation profiles S1–S3, S1–S5, S1–S7, S1–S8, decision 26). The file carries its own
 * {@code version}; a changed weight set (e.g. calibrated in D3) is a new file version, so every result can name the
 * exact weights it used ({@code SolutionReport.weightsVersion}).
 * <p>
 * Validation: schema {@code td-weights/1}, normalisation {@link EvaluationWeights#NORMALIZATION_VERSION}, known
 * criteria only, non-negative integers, no legacy criterion, at least one positive weight per profile.
 */
public final class WeightProfiles {

    public static final String RESOURCE = "weights/weights-v1.json";
    public static final String SCHEMA = "td-weights/1";

    private static volatile WeightProfiles loaded;

    private final String version;
    private final String status;
    private final Map<String, Map<Criterion, Integer>> profiles;

    private WeightProfiles(String version, String status, Map<String, Map<Criterion, Integer>> profiles) {
        this.version = version;
        this.status = status;
        this.profiles = profiles;
    }

    /** The profiles of {@value #RESOURCE}, loaded once. */
    public static WeightProfiles get() {
        WeightProfiles p = loaded;
        if (p == null) {
            try (InputStream in = WeightProfiles.class.getClassLoader().getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("missing classpath resource " + RESOURCE);
                }
                p = parse(new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
            } catch (IOException e) {
                throw new IllegalStateException("cannot read " + RESOURCE, e);
            }
            loaded = p;
        }
        return p;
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
        return new WeightProfiles(version, root.path("status").asString(""), Collections.unmodifiableMap(out));
    }

    public String version() {
        return version;
    }

    public String status() {
        return status;
    }

    public Map<String, Map<Criterion, Integer>> profiles() {
        return profiles;
    }
}
