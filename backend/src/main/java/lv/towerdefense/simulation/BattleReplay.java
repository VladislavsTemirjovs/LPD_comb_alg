package lv.towerdefense.simulation;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TargetPriority;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/**
 * Replay document of one recorded run (GAME_RULES §4.3): everything the frontend needs to play the battle back
 * without re-running physics, plus provenance (schema, simulator and rules versions) and a checksum of the event log.
 * Identical input gives an identical checksum (GAME_RULES §7.1); wall-clock time is never part of it.
 *
 * @param summary       the run's result without the event list
 * @param eventChecksum SHA-256 (hex) of the canonical event log, see {@link #checksum(List)}
 */
public record BattleReplay(String schema, String simulatorVersion, String rulesVersion, String scenarioId,
                           double tickSeconds, int baseHp, BattleResult.Mode mode, List<Integer> waves,
                           List<ReplayTower> towers, List<ReplayRoute> routes, BattleResult summary,
                           List<ReplayEvent> events, String eventChecksum) {

    public static final String SCHEMA = "td-replay/1";

    public record ReplayTower(String id, String type, int x, int y, double range, TargetPriority targeting) {
    }

    public record ReplayRoute(String id, List<Position> cells) {
    }

    /**
     * {@link SimEvent} in JSON-safe form: {@code enemyId}, {@code x}, {@code y} are null where not applicable
     * (instead of -1 / NaN).
     */
    public record ReplayEvent(long tick, double time, SimEvent.Type type, int wave, Integer enemyId, String enemyType,
                              String routeId, String towerId, Double x, Double y, double value) {

        static ReplayEvent of(SimEvent e) {
            return new ReplayEvent(e.tick(), e.time(), e.type(), e.wave(), e.enemyId() < 0 ? null : e.enemyId(),
                    e.enemyType(), e.routeId(), e.towerId(), Double.isNaN(e.x()) ? null : e.x(),
                    Double.isNaN(e.y()) ? null : e.y(), e.value());
        }
    }

    /**
     * @param simulator the simulator that produced {@code result}
     * @param result    a run with recorded events
     */
    public static BattleReplay of(BattleSimulator simulator, BattleResult result) {
        if (result.events().isEmpty()) {
            throw new IllegalArgumentException("the run has no events: run it with recordEvents = true");
        }
        Scenario s = simulator.scenario();
        List<ReplayTower> towers = simulator.towers().stream().map(o -> new ReplayTower(o.getId(), o.getType().id(),
                o.getCell().x(), o.getCell().y(), o.getType().range(),
                simulator.targetPriority(o.getType().id()))).toList();
        List<ReplayRoute> routes = s.map().routes().stream().map((Route r) -> new ReplayRoute(r.id(), r.cells()))
                .toList();
        return new BattleReplay(SCHEMA, BattleSimulator.VERSION, s.rules().version(), s.id(), s.rules().tickSeconds(),
                s.rules().baseHp(), result.mode(), result.waves().stream().map(WaveResult::wave).toList(), towers,
                routes, result.withoutEvents(), result.events().stream().map(ReplayEvent::of).toList(),
                checksum(result.events()));
    }

    /**
     * SHA-256 over one canonical line per event ({@code tick|type|wave|enemyId|enemyType|routeId|towerId|x|y|value},
     * doubles via {@link Double#toString}). The time field is derived from the tick and left out.
     */
    public static String checksum(List<SimEvent> events) {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        StringBuilder line = new StringBuilder(96);
        for (SimEvent e : events) {
            line.setLength(0);
            line.append(e.tick()).append('|').append(e.type()).append('|').append(e.wave()).append('|')
                    .append(e.enemyId()).append('|').append(e.enemyType()).append('|').append(e.routeId()).append('|')
                    .append(e.towerId()).append('|').append(e.x()).append('|').append(e.y()).append('|')
                    .append(e.value()).append('\n');
            md.update(line.toString().getBytes(StandardCharsets.UTF_8));
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
