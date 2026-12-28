package lv.towerdefense.bench;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.scenario.ScenarioFile;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** D1 — the generated dataset is valid, deterministic and identical to the files committed in datasets/d1. */
class ScenarioGeneratorTest {

    private static final Path COMMITTED = Path.of("..", "datasets", "d1");

    @Test
    void sameSeedGivesTheSameBytesAndOtherSeedsDiffer() {
        for (ScenarioGenerator.SizeClass c : ScenarioGenerator.CLASSES) {
            byte[] a = ScenarioGenerator.bytes(ScenarioGenerator.generate(c, 1));
            byte[] b = ScenarioGenerator.bytes(ScenarioGenerator.generate(c, 1));
            assertThat(a).isEqualTo(b);
            assertThat(ScenarioGenerator.bytes(ScenarioGenerator.generate(c, 2))).isNotEqualTo(a);
        }
    }

    @Test
    void everyInstanceHasItsClassShapeAndRoutesEndingAtOneBase() {
        for (ScenarioGenerator.SizeClass c : ScenarioGenerator.CLASSES) {
            for (int seed : ScenarioGenerator.SPLIT.keySet()) {
                ScenarioFile f = ScenarioGenerator.generate(c, seed);   // validated by the loader inside
                assertThat(f.map().width()).isEqualTo(c.width());
                assertThat(f.map().routes()).hasSize(c.routes());
                Position base = f.map().routes().getFirst().cells().getLast();
                assertThat(base.x()).isEqualTo(c.width() - 1);
                Set<Position> path = new HashSet<>();
                for (Route r : f.map().routes()) {
                    assertThat(r.cells().getLast()).isEqualTo(base);
                    assertThat(r.cells().getFirst().x()).isLessThan(c.width() - 1);   // spawn not on the base edge
                    assertThat(new HashSet<>(r.cells())).hasSameSizeAs(r.cells());
                    path.addAll(r.cells());
                }
                assertThat(f.map().obstacles()).doesNotContainAnyElementsOf(path);
                assertThat(f.budget()).isEqualTo(c.budget());
                assertThat(f.rules()).isEqualTo(ScenarioGenerator.RULES);
            }
        }
    }

    @Test
    void committedDatasetIsReproducible() throws IOException {
        JsonNode manifest = JsonMapper.builder().build().readTree(Files.readString(COMMITTED.resolve("manifest.json")));
        assertThat(manifest.path("generator").asString()).isEqualTo(ScenarioGenerator.VERSION);
        int n = 0;
        for (JsonNode e : manifest.path("instances")) {
            byte[] onDisk = Files.readAllBytes(COMMITTED.resolve(e.path("file").asString()));
            assertThat(ScenarioGenerator.sha256(onDisk)).as(e.path("id").asString())
                    .isEqualTo(e.path("sha256").asString());
            ScenarioGenerator.SizeClass c = ScenarioGenerator.CLASSES.stream()
                    .filter(k -> k.name().equals(e.path("class").asString())).findFirst().orElseThrow();
            assertThat(ScenarioGenerator.bytes(ScenarioGenerator.generate(c, e.path("seed").asInt())))
                    .as("regenerated " + e.path("id").asString()).isEqualTo(onDisk);
            Scenario s = InstanceProfiler.load(COMMITTED.resolve(e.path("file").asString()));
            assertThat(s.map().buildableCells()).hasSize(e.path("buildableCells").asInt());
            n++;
        }
        assertThat(n).isEqualTo(ScenarioGenerator.CLASSES.size() * ScenarioGenerator.SPLIT.size());
    }
}
