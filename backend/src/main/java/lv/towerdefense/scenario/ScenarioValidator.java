package lv.towerdefense.scenario;

import lv.towerdefense.domain.BuildableCell;
import lv.towerdefense.domain.EnemyType;
import lv.towerdefense.domain.GameMap;
import lv.towerdefense.domain.GameRules;
import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import lv.towerdefense.domain.RouteAssignment;
import lv.towerdefense.domain.Scenario;
import lv.towerdefense.domain.TowerStats;
import lv.towerdefense.domain.TowerType;
import lv.towerdefense.domain.WaveRules;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks that a scenario is well-formed before any optimization runs. Collects every error, not only the first.
 * <p>
 * Rules:
 * <ul>
 *   <li>id is non-blank, budget &ge; 0, maxTowers &ge; 1; map width and height &ge; 1;</li>
 *   <li>obstacles: inside the map, no duplicates, not on a route;</li>
 *   <li>routes: at least one; ids non-blank and unique; each route non-empty, inside the map, continuous
 *       (orthogonal steps) and without a repeated cell; all routes end in the same cell (the single base).
 *       Different routes may share cells (crossing / merging is allowed);</li>
 *   <li>at least one buildable cell; ids and positions unique, inside the map, not on a route, not an obstacle;</li>
 *   <li>at least one tower type; ids unique, price &gt; 0, range &gt; 0; if battle stats are given they must fit the
 *       tower kind (damage/cooldown, projectile speed, splash, chain, slow);</li>
 *   <li>targeting keys are tower types of the scenario;</li>
 *   <li>if a rules catalog is attached: baseHp &gt; 0, tick &gt; 0, every tower type has stats, enemy types are
 *       unique with hp/speed &gt; 0, armor in [0, 1), leak &ge; 1, firstWave &ge; 1, some enemy appears in wave 1;
 *       wave parameters are positive and the composition only names known enemy types, one of them available in
 *       wave 1;</li>
 *   <li>route assignment SHARES: shares only for existing route ids, each &gt; 0, at least one.</li>
 * </ul>
 */
public final class ScenarioValidator {

    private ScenarioValidator() {
    }

    /** Returns all validation errors; an empty list means the scenario is valid. */
    public static List<String> findErrors(Scenario scenario) {
        List<String> errors = new ArrayList<>();
        if (scenario == null) {
            errors.add("scenario is missing");
            return errors;
        }
        if (isBlank(scenario.id())) {
            errors.add("id must not be blank");
        }
        if (scenario.budget() < 0) {
            errors.add("budget must be >= 0, was " + scenario.budget());
        }
        if (scenario.maxTowers() < 1) {
            errors.add("maxTowers must be >= 1, was " + scenario.maxTowers());
        }
        validateMap(scenario.map(), errors);
        validateTowerTypes(scenario.towerTypes(), errors);
        validateTargeting(scenario, errors);
        if (scenario.rules() != null) {
            validateRules(scenario.rules(), scenario.towerTypes(), errors);
        }
        validateRouteAssignment(scenario.routeAssignment(), scenario.map(), errors);
        return errors;
    }

    /** Throws {@link InvalidScenarioException} listing every error, if any. */
    public static void validate(Scenario scenario) {
        List<String> errors = findErrors(scenario);
        if (!errors.isEmpty()) {
            throw new InvalidScenarioException(scenario == null ? "?" : scenario.id(), errors);
        }
    }

    private static void validateMap(GameMap map, List<String> errors) {
        if (map == null) {
            errors.add("map is missing");
            return;
        }
        if (map.width() < 1 || map.height() < 1) {
            errors.add("map size must be at least 1x1, was " + map.width() + "x" + map.height());
            return;
        }
        Set<Position> routeCells = validateRoutes(map, errors);
        Set<Position> obstacles = validateObstacles(map, routeCells, errors);
        validateBuildableCells(map, routeCells, obstacles, errors);
    }

    private static Set<Position> validateRoutes(GameMap map, List<String> errors) {
        Set<Position> all = new HashSet<>();
        if (map.routes().isEmpty()) {
            errors.add("at least one route is required");
            return all;
        }
        Set<String> ids = new HashSet<>();
        Position base = null;
        String baseRoute = null;
        for (int r = 0; r < map.routes().size(); r++) {
            Route route = map.routes().get(r);
            if (route == null) {
                errors.add("routes[" + r + "] is missing");
                continue;
            }
            String name = isBlank(route.id()) ? "routes[" + r + "]" : "route '" + route.id() + "'";
            if (isBlank(route.id())) {
                errors.add("routes[" + r + "] has a blank id");
            } else if (!ids.add(route.id())) {
                errors.add("duplicate route id '" + route.id() + "'");
            }
            List<Position> cells = route.cells();
            if (cells == null || cells.isEmpty()) {
                errors.add(name + " must contain at least one cell");
                continue;
            }
            Set<Position> own = new HashSet<>();
            Position previous = null;
            for (int i = 0; i < cells.size(); i++) {
                Position p = cells.get(i);
                if (p == null) {
                    errors.add(name + " cell[" + i + "] is missing");
                    previous = null;
                    continue;
                }
                if (!p.isInside(map.width(), map.height())) {
                    errors.add(name + " cell[" + i + "] " + p + " is outside the map");
                }
                if (!own.add(p)) {
                    errors.add(name + " cell[" + i + "] " + p + " repeats an earlier cell of the same route");
                }
                if (previous != null && !previous.isOrthogonallyAdjacentTo(p)) {
                    errors.add(name + " is not continuous between cell[" + (i - 1) + "] " + previous
                            + " and cell[" + i + "] " + p);
                }
                previous = p;
            }
            all.addAll(own);
            Position end = cells.get(cells.size() - 1);
            if (end != null) {
                if (base == null) {
                    base = end;
                    baseRoute = name;
                } else if (!base.equals(end)) {
                    errors.add(name + " ends at " + end + " but " + baseRoute + " ends at " + base
                            + " (all routes must end at the single base)");
                }
            }
        }
        return all;
    }

    private static Set<Position> validateObstacles(GameMap map, Set<Position> routeCells, List<String> errors) {
        Set<Position> obstacles = new HashSet<>();
        for (int i = 0; i < map.obstacles().size(); i++) {
            Position p = map.obstacles().get(i);
            if (p == null) {
                errors.add("obstacles[" + i + "] is missing");
                continue;
            }
            if (!p.isInside(map.width(), map.height())) {
                errors.add("obstacle " + p + " is outside the map");
            }
            if (!obstacles.add(p)) {
                errors.add("duplicate obstacle " + p);
            }
            if (routeCells.contains(p)) {
                errors.add("obstacle " + p + " lies on an enemy route");
            }
        }
        return obstacles;
    }

    private static void validateBuildableCells(GameMap map, Set<Position> routeCells, Set<Position> obstacles,
                                               List<String> errors) {
        List<BuildableCell> cells = map.buildableCells();
        if (cells.isEmpty()) {
            errors.add("at least one buildable cell is required");
            return;
        }
        Set<String> ids = new HashSet<>();
        Set<Position> positions = new HashSet<>();
        for (BuildableCell cell : cells) {
            if (cell == null) {
                errors.add("buildable cell entry is missing");
                continue;
            }
            if (isBlank(cell.id())) {
                errors.add("buildable cell at " + cell.position() + " has a blank id");
            } else if (!ids.add(cell.id())) {
                errors.add("duplicate buildable cell id '" + cell.id() + "'");
            }
            Position p = cell.position();
            if (!p.isInside(map.width(), map.height())) {
                errors.add("buildable cell '" + cell.id() + "' " + p + " is outside the map");
            }
            if (!positions.add(p)) {
                errors.add("buildable cell '" + cell.id() + "' duplicates position " + p);
            }
            if (routeCells.contains(p)) {
                errors.add("buildable cell '" + cell.id() + "' " + p + " lies on an enemy route");
            }
            if (obstacles.contains(p)) {
                errors.add("buildable cell '" + cell.id() + "' " + p + " is an obstacle");
            }
        }
    }

    private static void validateTowerTypes(List<TowerType> towerTypes, List<String> errors) {
        if (towerTypes == null || towerTypes.isEmpty()) {
            errors.add("at least one tower type is required");
            return;
        }
        Set<String> ids = new HashSet<>();
        for (TowerType type : towerTypes) {
            if (type == null) {
                errors.add("tower type entry is missing");
                continue;
            }
            if (isBlank(type.id())) {
                errors.add("tower type has a blank id");
            } else if (!ids.add(type.id())) {
                errors.add("duplicate tower type id '" + type.id() + "'");
            }
            if (type.price() <= 0) {
                errors.add("tower type '" + type.id() + "' price must be > 0, was " + type.price());
            }
            if (!(type.range() > 0)) {
                errors.add("tower type '" + type.id() + "' range must be > 0, was " + type.range());
            }
            if (type.stats() != null) {
                validateStats(type.id(), type.stats(), errors);
            }
        }
    }

    private static void validateStats(String id, TowerStats s, List<String> errors) {
        String t = "tower type '" + id + "' ";
        if (s.kind() == null) {
            errors.add(t + "stats.kind is missing");
            return;
        }
        if (!(s.cooldown() > 0)) {
            errors.add(t + "cooldown must be > 0, was " + s.cooldown());
        }
        switch (s.kind()) {
            case ARCHER, CANNON -> {
                positive(t, "damage", s.damage(), errors);
                positive(t, "projectileSpeed", s.projectileSpeed(), errors);
                if (s.kind() == lv.towerdefense.domain.TowerKind.CANNON) {
                    positive(t, "splashRadius", s.splashRadius(), errors);
                    fraction(t, "splashMinFraction", s.splashMinFraction(), errors);
                    fraction(t, "splashFalloff", s.splashFalloff(), errors);
                }
            }
            case MAGIC -> {
                positive(t, "damage", s.damage(), errors);
                positive(t, "chainRadius", s.chainRadius(), errors);
                fraction(t, "chainFactor", s.chainFactor(), errors);
            }
            case ICE -> {
                // SIM3c-1 (2026-12-28, replaces Q-R1-7 "Ice only slows"): optional small physical damage, >= 0
                if (!(s.damage() >= 0) || Double.isInfinite(s.damage())) {
                    errors.add(t + "ICE damage must be >= 0, was " + s.damage());
                }
                if (s.slowFraction() == null || !(s.slowFraction() > 0 && s.slowFraction() < 1)) {
                    errors.add(t + "slowFraction must be in (0, 1), was " + s.slowFraction());
                }
                positive(t, "slowDuration", s.slowDuration(), errors);
            }
        }
    }

    private static void positive(String t, String field, Double v, List<String> errors) {
        if (v == null || !(v > 0)) {
            errors.add(t + field + " must be > 0, was " + v);
        }
    }

    private static void fraction(String t, String field, Double v, List<String> errors) {
        if (v == null || !(v >= 0 && v <= 1)) {
            errors.add(t + field + " must be in [0, 1], was " + v);
        }
    }

    private static void validateTargeting(Scenario scenario, List<String> errors) {
        if (scenario.targeting() == null || scenario.towerTypes() == null) {
            return;
        }
        for (Map.Entry<String, ?> e : scenario.targeting().entrySet()) {
            boolean known = scenario.towerTypes().stream().anyMatch(t -> t != null && e.getKey().equals(t.id()));
            if (!known) {
                errors.add("targeting: unknown tower type '" + e.getKey() + "'");
            }
            if (e.getValue() == null) {
                errors.add("targeting of '" + e.getKey() + "' is missing");
            }
        }
    }

    private static void validateRules(GameRules rules, List<TowerType> towerTypes, List<String> errors) {
        String r = "rules " + rules.version() + ": ";
        if (rules.baseHp() <= 0) {
            errors.add(r + "baseHp must be > 0");
        }
        if (!(rules.tickSeconds() > 0)) {
            errors.add(r + "tickSeconds must be > 0");
        }
        if (towerTypes != null) {
            for (TowerType t : towerTypes) {
                if (t != null && t.stats() == null) {
                    errors.add(r + "tower type '" + t.id() + "' has no stats");
                }
            }
        }
        Set<String> enemyIds = new HashSet<>();
        boolean waveOne = false;
        List<EnemyType> enemies = rules.enemyTypes() == null ? List.of() : rules.enemyTypes();
        for (EnemyType e : enemies) {
            if (e == null) {
                errors.add(r + "enemy type entry is missing");
                continue;
            }
            String n = r + "enemy type '" + e.id() + "' ";
            if (isBlank(e.id()) || !enemyIds.add(e.id())) {
                errors.add(r + "enemy type id '" + e.id() + "' is blank or duplicate");
            }
            if (!(e.baseHp() > 0)) {
                errors.add(n + "baseHp must be > 0");
            }
            if (!(e.speed() > 0)) {
                errors.add(n + "speed must be > 0");
            }
            if (!(e.physicalArmor() >= 0 && e.physicalArmor() < 1)) {
                errors.add(n + "physicalArmor must be in [0, 1), was " + e.physicalArmor());
            }
            if (e.leakDamage() < 1) {
                errors.add(n + "leakDamage must be >= 1");
            }
            if (e.firstWave() < 1) {
                errors.add(n + "firstWave must be >= 1");
            }
            waveOne |= e.firstWave() == 1;
        }
        if (!waveOne) {
            errors.add(r + "no enemy type appears in wave 1");
        }
        WaveRules w = rules.waves();
        if (w == null) {
            errors.add(r + "waves are missing");
            return;
        }
        if (w.waves() < 1 || w.countBase() < 1 || w.countDivisor() < 1) {
            errors.add(r + "waves, countBase and countDivisor must be >= 1");
        }
        if (w.hpGrowthPerWave() < 0 || w.intervalStep() < 0 || w.pauseBetweenWaves() < 0) {
            errors.add(r + "hpGrowthPerWave, intervalStep and pauseBetweenWaves must be >= 0");
        }
        if (!(w.intervalMin() > 0) || w.intervalStart() < w.intervalMin()) {
            errors.add(r + "intervalMin must be > 0 and intervalStart >= intervalMin");
        }
        if (w.composition() == null || w.composition().isEmpty()) {
            errors.add(r + "wave composition is empty");
        } else {
            boolean firstWaveCovered = w.composition().stream().anyMatch(ew -> ew != null && enemies.stream()
                    .anyMatch(e -> e != null && e.id() != null && e.id().equals(ew.enemyType()) && e.firstWave() == 1));
            if (!firstWaveCovered) {
                errors.add(r + "wave composition has no enemy type available in wave 1");
            }
            for (WaveRules.EnemyWeight ew : w.composition()) {
                if (ew == null || !enemyIds.contains(ew.enemyType())) {
                    errors.add(r + "wave composition names unknown enemy type '"
                            + (ew == null ? null : ew.enemyType()) + "'");
                } else if (ew.weight() < 1) {
                    errors.add(r + "wave composition weight of '" + ew.enemyType() + "' must be >= 1");
                }
            }
        }
    }

    private static void validateRouteAssignment(RouteAssignment a, GameMap map, List<String> errors) {
        if (a == null || a.mode() == null) {
            errors.add("routeAssignment.mode is missing");
            return;
        }
        if (a.mode() != RouteAssignment.Mode.SHARES) {
            return;
        }
        if (a.shares() == null || a.shares().isEmpty()) {
            errors.add("routeAssignment SHARES needs at least one share");
            return;
        }
        Set<String> routeIds = new HashSet<>();
        if (map != null) {
            map.routes().forEach(rt -> {
                if (rt != null) {
                    routeIds.add(rt.id());
                }
            });
        }
        a.shares().forEach((routeId, share) -> {
            if (!routeIds.contains(routeId)) {
                errors.add("routeAssignment: unknown route '" + routeId + "'");
            }
            if (share == null || share < 1) {
                errors.add("routeAssignment: share of '" + routeId + "' must be >= 1");
            }
        });
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
