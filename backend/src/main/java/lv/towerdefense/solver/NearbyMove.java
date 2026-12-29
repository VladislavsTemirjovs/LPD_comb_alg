package lv.towerdefense.solver;

import ai.timefold.solver.core.api.domain.common.Lookup;
import ai.timefold.solver.core.preview.api.domain.metamodel.PlanningVariableMetaModel;
import ai.timefold.solver.core.preview.api.move.Move;
import ai.timefold.solver.core.preview.api.move.MutableSolutionView;
import lv.towerdefense.domain.DefensePlan;
import lv.towerdefense.domain.TowerOption;
import lv.towerdefense.domain.TowerPlacement;

import java.util.List;
import java.util.SequencedCollection;

/**
 * P1-N1 local tower move: one built tower is moved to a buildable cell near its current cell (and may change its type
 * there). In game terms it is a small shift of one tower; as a Timefold move it is a ChangeMove whose value is drawn
 * from a small neighbourhood of the slot's current cell instead of from all options. Chosen by
 * {@link NearbyMoveFactory}; the move only assigns the value. Undo is handled by Timefold (preview Move API).
 */
public final class NearbyMove implements Move<DefensePlan> {

    private final TowerPlacement slot;
    private final TowerOption value;

    NearbyMove(TowerPlacement slot, TowerOption value) {
        this.slot = slot;
        this.value = value;
    }

    TowerPlacement slot() {
        return slot;
    }

    TowerOption value() {
        return value;
    }

    @Override
    @SuppressWarnings("unchecked")
    public void execute(MutableSolutionView<DefensePlan> view) {
        var variable = (PlanningVariableMetaModel<DefensePlan, TowerPlacement, TowerOption>) view.getSolutionMetaModel()
                .genuineEntity(TowerPlacement.class).<TowerOption>variable("option");
        view.changeVariable(variable, slot, value);
    }

    @Override
    public Move<DefensePlan> rebase(Lookup lookup) {
        return new NearbyMove(lookup.lookUpWorkingObject(slot), lookup.lookUpWorkingObject(value));
    }

    @Override
    public SequencedCollection<Object> getPlanningEntities() {
        return List.of(slot);
    }

    @Override
    public SequencedCollection<Object> getPlanningValues() {
        return List.of(value);
    }

    @Override
    public String describe() {
        return "NearbyMove";
    }

    @Override
    public String toString() {
        return "NearbyMove[" + slot.getId() + " {" + slot.getOption() + " -> " + value + "}]";
    }
}
