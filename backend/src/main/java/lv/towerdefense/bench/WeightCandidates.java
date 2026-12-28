package lv.towerdefense.bench;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.SplittableRandom;

/**
 * D3 — weight vectors to try (decision D-Q1: only w1…w8 are calibrated; formulas stay). Reproducible from a seed:
 * <ol>
 *   <li>the four ablation profiles (equal weights, PROFILE_S1_S3 … PROFILE_S1_S8);</li>
 *   <li>the eight single criteria ({@code S1=1} … {@code S8=1});</li>
 *   <li>{@code n} random points of the weight simplex: Dirichlet(1,…,1) over S1…S8 (uniform on the simplex), scaled
 *       to integers summing to about {@code scale}; only the ratios matter because scoring normalises by Σw.</li>
 * </ol>
 * Output: one spec per line, accepted by {@code BenchmarkRunner --weights-file}.
 */
public final class WeightCandidates {

    public static final int CRITERIA = 8;

    private WeightCandidates() {
    }

    public static List<String> generate(int n, long seed, int scale) {
        LinkedHashSet<String> out = new LinkedHashSet<>(List.of("PROFILE_S1_S3", "PROFILE_S1_S5", "PROFILE_S1_S7",
                "PROFILE_S1_S8"));
        for (int i = 1; i <= CRITERIA; i++) {
            out.add("S" + i + "=1");
        }
        SplittableRandom rnd = new SplittableRandom(seed);
        int target = out.size() + n;
        while (out.size() < target) {
            double[] g = new double[CRITERIA];
            double sum = 0;
            for (int i = 0; i < CRITERIA; i++) {
                g[i] = -Math.log(1 - rnd.nextDouble());   // Exp(1) = Gamma(1); normalised → Dirichlet(1)
                sum += g[i];
            }
            List<String> parts = new ArrayList<>();
            for (int i = 0; i < CRITERIA; i++) {
                int w = (int) Math.round(scale * g[i] / sum);
                parts.add("S" + (i + 1) + "=" + w);
            }
            if (parts.stream().anyMatch(p -> !p.endsWith("=0"))) {
                out.add(String.join(",", parts));
            }
        }
        return List.copyOf(out);
    }

    /** Arguments: {@code n seed [scale=20]}; prints the specs. */
    public static void main(String[] args) {
        int n = Integer.parseInt(args[0]);
        long seed = Long.parseLong(args[1]);
        int scale = args.length > 2 ? Integer.parseInt(args[2]) : 20;
        generate(n, seed, scale).forEach(System.out::println);
    }
}
