package lv.towerdefense.bench;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import tools.jackson.databind.json.JsonMapper;

/**
 * Environment record written next to a benchmark output ({@code <out>.env.json}): what ran, where and how long.
 * Contains no host name, user name, paths outside the arguments, environment values or license data; only the
 * CPU model identifier is read from the environment.
 */
public final class RunManifest {

    private RunManifest() {
    }

    public static Map<String, Object> describe(String[] args, int threads, int runs, long startMillis, long endMillis) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schema", "td-run-env/1");
        m.put("tool", callerTool());
        m.put("args", List.of(args));
        m.put("threads", threads);
        m.put("runs", runs);
        m.put("startedAt", Instant.ofEpochMilli(startMillis).toString());
        m.put("endedAt", Instant.ofEpochMilli(endMillis).toString());
        m.put("wallMs", endMillis - startMillis);
        m.put("java", System.getProperty("java.version"));
        m.put("jvm", System.getProperty("java.vm.name") + " " + System.getProperty("java.vm.version"));
        m.put("jvmVendor", System.getProperty("java.vm.vendor"));
        m.put("jvmArgs", ManagementFactory.getRuntimeMXBean().getInputArguments().stream()
                .filter(a -> a.startsWith("-X") || a.startsWith("-Dtd.")).toList());
        m.put("maxHeapMb", Runtime.getRuntime().maxMemory() / (1024 * 1024));
        m.put("os", System.getProperty("os.name") + " " + System.getProperty("os.version") + " "
                + System.getProperty("os.arch"));
        m.put("logicalCpus", Runtime.getRuntime().availableProcessors());
        String cpu = System.getenv("PROCESSOR_IDENTIFIER");
        m.put("cpu", cpu == null ? "unknown" : cpu);
        Package tf = ai.timefold.solver.core.api.solver.SolverFactory.class.getPackage();
        m.put("timefold", tf == null || tf.getImplementationVersion() == null ? "unknown" : tf.getImplementationVersion());
        m.put("gitCommit", git("rev-parse", "HEAD"));
        String dirty = git("status", "--porcelain", "--untracked-files=no");
        m.put("gitDirty", dirty.equals("unknown") ? "unknown" : Boolean.toString(!dirty.isBlank()));
        return m;
    }

    public static void write(Path file, String[] args, int threads, int runs, long startMillis, long endMillis)
            throws IOException {
        Files.writeString(file, JsonMapper.builder().build().writerWithDefaultPrettyPrinter()
                .writeValueAsString(describe(args, threads, runs, startMillis, endMillis)) + "\n", StandardCharsets.UTF_8);
    }

    private static String callerTool() {
        return StackWalker.getInstance().walk(s -> s.map(StackWalker.StackFrame::getClassName)
                .filter(c -> !c.equals(RunManifest.class.getName())).findFirst().orElse("unknown"));
    }

    private static String git(String... cmd) {
        try {
            String[] full = new String[cmd.length + 1];
            full[0] = "git";
            System.arraycopy(cmd, 0, full, 1, cmd.length);
            Process p = new ProcessBuilder(full).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0) {
                return "unknown";
            }
            return out;
        } catch (IOException e) {
            return "unknown";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "unknown";
        }
    }
}
