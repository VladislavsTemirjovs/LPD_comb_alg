package lv.towerdefense.bench;

import lv.towerdefense.domain.Criterion;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * D2 — the two non-Timefold initial layouts of decision 36 (Timefold's FIRST_FIT construction heuristic is the
 * third). Both fill the plan's slots in order and leave the rest EMPTY; both are always hard-feasible (distinct cells,
 * total price within budget, at most maxTowers towers).
 */
public final class InitialSolutions {

    private InitialSolutions() {
    }

    /** Soft score of the plan as the constraints compute it (sum of the criterion points; equal by test). */
    public static long softScore(DefensePlan plan) {
        long sum = 0;
        for (Criterion c : Criterion.values()) {
            sum += plan.criterionPoints(c);
        }
        return sum;
    }

    /**
     * Custom greedy: slot by slot, place the feasible option that gives the highest total soft score (true marginal
     * gain of the objective, S2/S6/S7/S8 interactions included); stop when no option beats leaving the slot EMPTY.
     * Ties: the earlier option in the plan's option order. Cost O(maxTowers · options · score evaluation).
     */
    public static void greedy(DefensePlan plan) {
        List<TowerOption> options = plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList();
        TowerOption empty = emptyOption(plan);
        Set<String> used = new HashSet<>();
        int spent = 0;
        for (TowerPlacement slot : plan.getPlacements()) {
            slot.setOption(empty);
        }
        for (TowerPlacement slot : plan.getPlacements()) {
            long best = softScore(plan);   // value of leaving this slot empty
            TowerOption choice = null;
            for (TowerOption o : options) {
                if (used.contains(o.getCell().id()) || spent + o.getPrice() > plan.getBudget()) {
                    continue;
                }
                slot.setOption(o);
                long v = softScore(plan);
                if (v > best) {
                    best = v;
                    choice = o;
                }
            }
            slot.setOption(choice == null ? empty : choice);
            if (choice == null) {
                break;
            }
            used.add(choice.getCell().id());
            spent += choice.getPrice();
        }
    }

    /**
     * Reproducible random feasible layout: options in a seeded random order; a target count k uniform in
     * 1…maxTowers; each option is taken if its cell is free and it fits the remaining budget, until k towers.
     */
    public static void random(DefensePlan plan, long seed) {
        SplittableRandom rnd = new SplittableRandom(seed);
        List<TowerOption> options = new ArrayList<>(plan.getTowerOptions().stream().filter(o -> !o.isEmpty()).toList());
        for (int i = options.size() - 1; i > 0; i--) {
            int j = rnd.nextInt(i + 1);
            TowerOption t = options.get(i);
            options.set(i, options.get(j));
            options.set(j, t);
        }
        int k = 1 + rnd.nextInt(plan.getPlacements().size());
        TowerOption empty = emptyOption(plan);
        plan.getPlacements().forEach(p -> p.setOption(empty));
        Set<String> used = new HashSet<>();
        int spent = 0, n = 0;
        for (TowerOption o : options) {
            if (n == k) {
                break;
            }
            if (!used.contains(o.getCell().id()) && spent + o.getPrice() <= plan.getBudget()) {
                plan.getPlacements().get(n++).setOption(o);
                used.add(o.getCell().id());
                spent += o.getPrice();
            }
        }
    }

    private static TowerOption emptyOption(DefensePlan plan) {
        return plan.getTowerOptions().stream().filter(TowerOption::isEmpty).findFirst().orElseThrow();
    }
}
