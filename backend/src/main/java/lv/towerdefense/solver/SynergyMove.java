package lv.towerdefense.solver;

import ai.timefold.solver.core.api.domain.common.Lookup;
import ai.timefold.solver.core.preview.api.domain.metamodel.PlanningVariableMetaModel;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.MutableSolutionView;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.ArrayList;
import java.util.List;
import java.util.SequencedCollection;

/**
 * B8b selective two-tower move (decision B8-4): builds both towers of one precomputed positive S8 pair in one step,
 * by setting one or two slots. Slots and values are chosen by {@link SynergyMoveFactory}; the move only assigns them.
 * Undo is handled by Timefold (the preview Move API records the variable changes).
 */
public final class SynergyMove implements Move<DefensePlan> {

    private final List<TowerPlacement> slots;
    private final List<TowerOption> values;

    SynergyMove(List<TowerPlacement> slots, List<TowerOption> values) {
        if (slots.isEmpty() || slots.size() != values.size()) {
            throw new IllegalArgumentException("one value per slot, at least one slot");
        }
        this.slots = List.copyOf(slots);
        this.values = List.copyOf(values);
    }

    List<TowerPlacement> slots() {
        return slots;
    }

    List<TowerOption> values() {
        return values;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(MutableSolutionView<DefensePlan> view) {
        var variable = (PlanningVariableMetaModel<DefensePlan, TowerPlacement, TowerOption>) view.getSolutionMetaModel()
                .genuineEntity(TowerPlacement.class).<TowerOption>variable("option");
        for (int i = 0; i < slots.size(); i++) {
            view.changeVariable(variable, slots.get(i), values.get(i));
        }
    }

    @Override
    public Move<DefensePlan> rebase(Lookup lookup) {
        List<TowerPlacement> s = new ArrayList<>(slots.size());
        List<TowerOption> v = new ArrayList<>(values.size());
        for (int i = 0; i < slots.size(); i++) {
            s.add(lookup.lookUpWorkingObject(slots.get(i)));
            v.add(lookup.lookUpWorkingObject(values.get(i)));
        }
        return new SynergyMove(s, v);
    }

    @Override
    public SequencedCollection<Object> getPlanningEntities() {
        return List.copyOf(slots);
    }

    @Override
    public SequencedCollection<Object> getPlanningValues() {
        return List.copyOf(values);
    }

    @Override
    public String describe() {
        return "SynergyMove";
    }

    @Override
    public String toString() {
        StringBuilder b = new StringBuilder("SynergyMove[");
        for (int i = 0; i < slots.size(); i++) {
            b.append(i == 0 ? "" : ", ").append(slots.get(i).getId()).append(" {").append(slots.get(i).getOption())
                    .append(" -> ").append(values.get(i)).append('}');
        }
        return b.append(']').toString();
    }
}
