package lv.towerdefense.solver;

import ai.timefold.solver.core.impl.heuristic.selector.move.factory.MoveIteratorFactory;
import ai.timefold.solver.core.impl.score.director.ScoreDirector;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.random.RandomGenerator;

/**
 * P1-N1 {@link NearbyMove} source. For every built option the neighbours are precomputed once per phase: all tower
 * options (any type) on a buildable cell within Chebyshev distance {@link #setRadius radius} (default 2) of its cell,
 * the option itself excluded. A move draws one slot that holds a tower uniformly at random and then one of its
 * neighbours. The draw is redrawn (up to {@value #MAX_TRIES} times) while the target cell is held by another tower or
 * the layout would exceed the budget; after that the last draw is returned and the acceptor rejects it like any worse
 * move. Without built towers the iterator is empty, so the move does not compete in the union selector.
 * <p>
 * Motivation: a plain ChangeMove draws its value from all |cells| × 4 options, so a small shift of a good tower is
 * rare on large maps ({@code 1/|cells|}); this move proposes exactly such shifts. It adds no new reachable layout
 * (the ChangeMove neighbourhood already contains it), only changes the selection probability. Random selection only.
 */
public class NearbyMoveFactory implements MoveIteratorFactory<DefensePlan, NearbyMove> {

    public static final int DEFAULT_RADIUS = 2;
    static final int MAX_TRIES = 20;

    private int radius = DEFAULT_RADIUS;
    private Map<TowerOption, List<TowerOption>> near = Map.of();

    /** Custom property {@code radius}: the Chebyshev distance (cells) of a target cell from the current cell. */
    public void setRadius(int radius) {
        if (radius < 1) {
            throw new IllegalArgumentException("radius must be >= 1, was " + radius);
        }
        this.radius = radius;
    }

    public int getRadius() {
        return radius;
    }

    @Override
    public void phaseStarted(ScoreDirector<DefensePlan> scoreDirector) {
        near = neighbours(scoreDirector.getWorkingSolution().getTowerOptions(), radius);
    }

    @Override
    public void phaseEnded(ScoreDirector<DefensePlan> scoreDirector) {
        near = Map.of();
    }

    /** Built options → options within Chebyshev distance {@code r} (identity map over the working objects). */
    static Map<TowerOption, List<TowerOption>> neighbours(List<TowerOption> options, int r) {
        Map<String, List<TowerOption>> byCell = new HashMap<>();
        List<TowerOption> built = options.stream().filter(o -> !o.isEmpty()).toList();
        for (TowerOption o : built) {
            byCell.computeIfAbsent(o.getCell().x() + "," + o.getCell().y(), k -> new ArrayList<>()).add(o);
        }
        Map<TowerOption, List<TowerOption>> out = new IdentityHashMap<>();
        for (TowerOption o : built) {
            List<TowerOption> list = new ArrayList<>();
            for (int dx = -r; dx <= r; dx++) {
                for (int dy = -r; dy <= r; dy++) {
                    for (TowerOption n : byCell.getOrDefault((o.getCell().x() + dx) + "," + (o.getCell().y() + dy),
                            List.of())) {
                        if (n != o) {
                            list.add(n);
                        }
                    }
                }
            }
            out.put(o, List.copyOf(list));
        }
        return out;
    }

    @Override
    public long getSize(ScoreDirector<DefensePlan> scoreDirector) {
        return near.values().stream().mapToLong(List::size).sum();
    }

    @Override
    public Iterator<NearbyMove> createOriginalMoveIterator(ScoreDirector<DefensePlan> scoreDirector) {
        throw new UnsupportedOperationException("NearbyMove supports random selection only");
    }

    @Override
    public Iterator<NearbyMove> createRandomMoveIterator(ScoreDirector<DefensePlan> scoreDirector,
                                                         RandomGenerator random) {
        Map<TowerOption, List<TowerOption>> pool = near;
        return new Iterator<>() {
            NearbyMove next;

            @Override
            public boolean hasNext() {
                if (next == null) {
                    next = draw(scoreDirector.getWorkingSolution(), pool, random);
                }
                return next != null;
            }

            @Override
            public NearbyMove next() {
                if (!hasNext()) {
                    throw new NoSuchElementException();
                }
                NearbyMove m = next;
                next = null;
                return m;
            }
        };
    }

    /** One move for the current working solution; {@code null} if no slot holds a tower with neighbours. */
    static NearbyMove draw(DefensePlan plan, Map<TowerOption, List<TowerOption>> pool, RandomGenerator random) {
        List<TowerPlacement> active = plan.getPlacements().stream()
                .filter(p -> p.isActive() && !pool.getOrDefault(p.getOption(), List.of()).isEmpty()).toList();
        if (active.isEmpty()) {
            return null;
        }
        NearbyMove last = null;
        for (int t = 0; t < MAX_TRIES; t++) {
            TowerPlacement slot = active.get(random.nextInt(active.size()));
            List<TowerOption> targets = pool.get(slot.getOption());
            NearbyMove m = new NearbyMove(slot, targets.get(random.nextInt(targets.size())));
            last = m;
            if (feasibleAfter(plan, m)) {
                return m;
            }
        }
        return last;
    }

    /** Hard feasibility after {@code m}: no shared cell, total price ≤ budget. */
    static boolean feasibleAfter(DefensePlan plan, NearbyMove m) {
        Set<String> cells = new HashSet<>();
        int spent = 0;
        for (TowerPlacement p : plan.getPlacements()) {
            TowerOption o = p == m.slot() ? m.value() : p.getOption();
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
