package lv.towerdefense.solver;

import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.SynergyPair;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * B8b {@link SynergyMove} source (decision B8-4). Candidates: the {@link #setTopPairs top K} (default 100) positive S8
 * pairs of {@link DefensePlan#getSynergyPairs()}. Each move draws one candidate uniformly at random and puts every
 * tower of the pair that is not built yet into a slot:
 * <ol>
 *   <li>a slot whose tower stands on the same cell (replaced in place, so no collision is created), else</li>
 *   <li>a slot without a tower (EMPTY or unassigned), else</li>
 *   <li>a random slot that does not hold the other tower of the pair.</li>
 * </ol>
 * Pairs that are already fully built are skipped. The resulting layout is checked for hard feasibility (no two towers
 * on one cell, total price ≤ budget); an infeasible draw is redrawn, up to {@value #MAX_TRIES} times, after which the
 * last draw is returned anyway (the acceptor then rejects it like any other worse move). Without candidates (S8
 * weight 0 or no positive pair) the iterator is empty, so the move never competes in the union selector.
 * <p>
 * Random selection only: the move is meant for local search with a random union of neighbourhoods.
 */
public class SynergyMoveFactory implements MoveIteratorFactory<DefensePlan, SynergyMove> {

    public static final int DEFAULT_TOP_PAIRS = 100;
    static final int MAX_TRIES = 20;

    private int topPairs = DEFAULT_TOP_PAIRS;
    private List<TowerOption[]> candidates = List.of();

    /** Custom property {@code topPairs} (K): how many of the best positive pairs are candidates. */
    public void setTopPairs(int topPairs) {
        if (topPairs < 1) {
            throw new IllegalArgumentException("topPairs must be >= 1, was " + topPairs);
        }
        this.topPairs = topPairs;
    }

    public int getTopPairs() {
        return topPairs;
    }

    @Override
    public void phaseStarted(ScoreDirector<DefensePlan> scoreDirector) {
        candidates = candidates(scoreDirector.getWorkingSolution(), topPairs);
    }

    @Override
    public void phaseEnded(ScoreDirector<DefensePlan> scoreDirector) {
        candidates = List.of();
    }

    /** The first {@code k} synergy pairs as working option objects. */
    static List<TowerOption[]> candidates(DefensePlan plan, int k) {
        Map<String, TowerOption> byId = new HashMap<>();
        plan.getTowerOptions().forEach(o -> byId.put(o.getId(), o));
        List<TowerOption[]> out = new ArrayList<>();
        for (SynergyPair p : plan.getSynergyPairs()) {
            if (out.size() == k) {
                break;
            }
            TowerOption a = byId.get(p.a()), b = byId.get(p.b());
            if (a != null && b != null) {
                out.add(new TowerOption[]{a, b});
            }
        }
        return List.copyOf(out);
    }

    @Override
    public long getSize(ScoreDirector<DefensePlan> scoreDirector) {
        return candidates.size();
    }

    @Override
    public Iterator<SynergyMove> createOriginalMoveIterator(ScoreDirector<DefensePlan> scoreDirector) {
        throw new UnsupportedOperationException("SynergyMove supports random selection only");
    }

    @Override
    public Iterator<SynergyMove> createRandomMoveIterator(ScoreDirector<DefensePlan> scoreDirector,
                                                          RandomGenerator random) {
        List<TowerOption[]> pool = candidates;
        return new Iterator<>() {
            @Override
            public boolean hasNext() {
                return !pool.isEmpty();
            }

            @Override
            public SynergyMove next() {
                if (pool.isEmpty()) {
                    throw new NoSuchElementException();
                }
                return draw(scoreDirector.getWorkingSolution(), pool, random);
            }
        };
    }

    /** One move for the current working solution; {@code null} only if every candidate pair is already built. */
    static SynergyMove draw(DefensePlan plan, List<TowerOption[]> pool, RandomGenerator random) {
        SynergyMove last = null;
        for (int t = 0; t < MAX_TRIES; t++) {
            TowerOption[] pair = pool.get(random.nextInt(pool.size()));
            SynergyMove m = build(plan.getPlacements(), pair, random);
            if (m == null) {
                continue;
            }
            last = m;
            if (feasibleAfter(plan, m)) {
                return m;
            }
        }
        if (last != null) {
            return last;
        }
        // every draw hit a fully built pair: fall back to the first candidate that is not fully built
        for (TowerOption[] pair : pool) {
            SynergyMove m = build(plan.getPlacements(), pair, random);
            if (m != null) {
                return m;
            }
        }
        // the whole pool is built: re-assign one tower to itself is a no-op, Timefold skips such moves
        TowerPlacement slot = plan.getPlacements().stream().filter(p -> p.getOption() == pool.getFirst()[0])
                .findFirst().orElse(plan.getPlacements().getFirst());
        return new SynergyMove(List.of(slot), List.of(slot.getOption() == null ? pool.getFirst()[0] : slot.getOption()));
    }

    /** Slot assignment for one pair; {@code null} if both towers are already built. */
    static SynergyMove build(List<TowerPlacement> slots, TowerOption[] pair, RandomGenerator random) {
        Set<TowerPlacement> reserved = new HashSet<>();
        List<TowerOption> missing = new ArrayList<>(2);
        for (TowerOption o : pair) {
            TowerPlacement holder = slots.stream().filter(p -> p.getOption() == o).findFirst().orElse(null);
            if (holder != null) {
                reserved.add(holder);
            } else {
                missing.add(o);
            }
        }
        if (missing.isEmpty()) {
            return null;
        }
        List<TowerPlacement> targets = new ArrayList<>(2);
        for (TowerOption o : missing) {
            TowerPlacement target = slots.stream()
                    .filter(p -> !reserved.contains(p) && p.isActive() && p.getCellId().equals(o.getCell().id()))
                    .findFirst().orElse(null);
            if (target == null) {
                target = slots.stream().filter(p -> !reserved.contains(p) && !p.isActive()).findFirst().orElse(null);
            }
            if (target == null) {
                List<TowerPlacement> free = slots.stream().filter(p -> !reserved.contains(p)).toList();
                if (free.isEmpty()) {
                    return null;   // maxTowers < 2 and the other tower holds the only slot
                }
                target = free.get(random.nextInt(free.size()));
            }
            reserved.add(target);
            targets.add(target);
        }
        return new SynergyMove(targets, missing);
    }

    /** Hard feasibility of the layout after {@code m}: no shared cell, total price ≤ budget. */
    static boolean feasibleAfter(DefensePlan plan, SynergyMove m) {
        Set<String> cells = new HashSet<>();
        int spent = 0;
        for (TowerPlacement p : plan.getPlacements()) {
            int i = m.slots().indexOf(p);
            TowerOption o = i >= 0 ? m.values().get(i) : p.getOption();
            if (o == null || o.isEmpty()) {
                continue;
            }
            if (!cells.add(o.getCell().id())) {
                return false;
            }
            spent += o.getPrice();
        }
        return spent <= plan.getBudget();
    }
}
