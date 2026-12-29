package lv.towerdefense.bench;

import lv.towerdefense.domain.Scenario;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** P1-I2 — manual layouts are scored and battled exactly like solver results. */
class ManualComparisonTest {

    private static final Scenario XS = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8.json");
    // a fixture layout (the exhaustive EQUAL_IMPLEMENTED optimum, 650 143; battle 40 waves, see EXP-19)
    private static final List<String> LAYOUT = List.of("c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer");

    @Test
    void aLayoutGetsTheSameSoftScoreAndBattleAsInTheSolver() {
        var r = ManualComparison.evaluate(XS, "t", "manual", 0, "EQUAL_IMPLEMENTED", LAYOUT);
        assertThat(r.soft()).isEqualTo(650_143);
        assertThat(r.feasible()).isTrue();
        assertThat(r.battle().wavesCompleted()).isEqualTo(40);
        assertThat(r.price()).isLessThanOrEqualTo(r.budget());
        var over = ManualComparison.evaluate(XS, "t", "manual", 0, "EQUAL_IMPLEMENTED",
                List.of("c2-3/cannon", "c4-3/cannon", "c3-5/cannon", "c5-5/cannon"));
        assertThat(over.feasible()).isFalse();   // over budget: reported, not rejected
        assertThatThrownBy(() -> ManualComparison.evaluate(XS, "t", "manual", 0, "EQUAL_IMPLEMENTED",
                List.of("c9-9/laser"))).hasMessageContaining("unknown tower option");
    }

    @Test
    void readsTheLayoutFileAndRunsTheComparison(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("m.json");
        Files.writeString(f, """
                {"schema": "td-manual/1", "layouts": [
                  {"scenario": "xs-8x8", "author": "a", "towers": ["c2-3/cannon", "c4-3/cannon", "c3-5/archer", "c5-5/archer"]}]}""");
        var layouts = ManualComparison.read(f);
        assertThat(layouts).hasSize(1);
        assertThat(layouts.getFirst().towers()).isEqualTo(LAYOUT);
        assertThat(ManualComparison.scenario("xs-8x8", dir).id()).isEqualTo(XS.id());
        Path out = dir.resolve("o.csv");
        ManualComparison.main(new String[]{"--manual", f.toString(), "--out", out.toString(), "--weights",
                "EQUAL_IMPLEMENTED", "--seeds", "0", "--limit", "other=3000"});
        List<String> lines = Files.readAllLines(out);
        assertThat(lines.getFirst()).isEqualTo(ManualComparison.HEADER);
        assertThat(lines).hasSize(3);   // header, the manual layout, one solver run
        assertThat(lines.get(1)).startsWith(XS.id() + ",a,manual,0,EQUAL_IMPLEMENTED,650143,true");
        assertThat(lines.get(2)).contains(",timefold,solver-TS,0,EQUAL_IMPLEMENTED,");
        Files.writeString(f, "{\"schema\": \"x\", \"layouts\": []}");
        assertThatThrownBy(() -> ManualComparison.read(f)).hasMessageContaining("schema");
    }
}
