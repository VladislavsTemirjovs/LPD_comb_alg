package lv.towerdefense.simulation;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.OptionMetrics;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.scenario.ScenarioLoader;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SIM3: replay document, provenance and event-log checksum (GAME_RULES §4.3, §7.1). */
class BattleReplayTest {

    private final Scenario xs = ScenarioLoader.loadFromClasspath("scenarios/xs-8x8-r1-0.1.json");

    private TowerOption t(int x, int y, String typeId) {
        TowerType type = xs.towerTypes().stream().filter(tt -> tt.id().equals(typeId)).findFirst().orElseThrow();
        return TowerOption.of(new BuildableCell("c" + x + "-" + y, x, y), type, OptionMetrics.NONE);
    }

    private List<TowerOption> mixed() {
        return List.of(t(3, 3, "magic"), t(4, 3, "ice"), t(3, 5, "archer"), t(4, 5, "cannon"));
    }

    @Test
    void identicalInputGivesAnIdenticalChecksum() {
        BattleSimulator sim = new BattleSimulator(xs, mixed());
        String first = BattleReplay.of(sim, sim.runFullBattle(true)).eventChecksum();
        String again = BattleReplay.of(sim, sim.runFullBattle(true)).eventChecksum();
        List<TowerOption> reversed = new ArrayList<>(mixed());
        Collections.reverse(reversed);
        BattleSimulator other = new BattleSimulator(xs, reversed);
        assertThat(first).hasSize(64).isEqualTo(again)
                .isEqualTo(BattleReplay.of(other, other.runFullBattle(true)).eventChecksum());
        // any change in the layout changes the log
        BattleSimulator changed = new BattleSimulator(xs, List.of(t(3, 3, "magic"), t(4, 3, "ice"),
                t(3, 5, "archer"), t(5, 5, "cannon")));
        assertThat(BattleReplay.of(changed, changed.runFullBattle(true)).eventChecksum()).isNotEqualTo(first);
    }

    @Test
    void replayCarriesProvenanceTowersRoutesAndTheSummary() {
        BattleSimulator sim = new BattleSimulator(xs, mixed());
        BattleResult run = sim.runIndependentWave(25, true);
        BattleReplay replay = BattleReplay.of(sim, run);
        assertThat(replay.schema()).isEqualTo("td-replay/1");
        assertThat(replay.simulatorVersion()).isEqualTo(BattleSimulator.VERSION);
        assertThat(replay.rulesVersion()).isEqualTo("r1-0.1");
        assertThat(replay.scenarioId()).isEqualTo(xs.id());
        assertThat(replay.tickSeconds()).isEqualTo(0.05);
        assertThat(replay.mode()).isEqualTo(BattleResult.Mode.INDEPENDENT_WAVE);
        assertThat(replay.waves()).containsExactly(25);
        assertThat(replay.towers()).extracting(BattleReplay.ReplayTower::id)
                .containsExactly("c3-3/magic", "c3-5/archer", "c4-3/ice", "c4-5/cannon");
        assertThat(replay.towers().getFirst().targeting()).isEqualTo(TargetPriority.STRONGEST);
        assertThat(replay.routes()).hasSize(xs.map().routes().size());
        assertThat(replay.summary().events()).isEmpty();
        assertThat(replay.summary().withoutEvents()).isSameAs(replay.summary());
        assertThat(replay.summary().baseDamageTaken()).isEqualTo(run.baseDamageTaken());
        assertThat(replay.events()).hasSize(run.events().size());
    }

    @Test
    void replaySerialisesToStrictJson() {
        BattleSimulator sim = new BattleSimulator(xs, mixed());
        BattleReplay replay = BattleReplay.of(sim, sim.runIndependentWave(10, true));
        JsonMapper mapper = JsonMapper.builder().build();
        String json = mapper.writeValueAsString(replay);
        assertThat(json).doesNotContain("NaN").doesNotContain("Infinity");
        JsonNode root = mapper.readTree(json);
        assertThat(root.get("schema").asString()).isEqualTo("td-replay/1");
        JsonNode waveStart = root.get("events").get(0);
        assertThat(waveStart.get("type").asString()).isEqualTo("WAVE_START");
        assertThat(waveStart.get("x").isNull()).isTrue();
        assertThat(waveStart.get("enemyId").isNull()).isTrue();
        // summary totals equal the event log
        long hits = 0;
        double useful = 0;
        for (JsonNode e : root.get("events")) {
            if (e.get("type").asString().equals("HIT")) {
                hits++;
                useful += e.get("value").asDouble();
            }
        }
        assertThat(hits).isPositive();
        assertThat(useful).isCloseTo(root.get("summary").get("usefulDamageDealt").asDouble(),
                org.assertj.core.api.Assertions.within(1e-6));
    }

    @Test
    void aRunWithoutEventsCannotBeReplayed() {
        BattleSimulator sim = new BattleSimulator(xs, mixed());
        assertThatThrownBy(() -> BattleReplay.of(sim, sim.runIndependentWave(10, false)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("recordEvents");
    }
}
