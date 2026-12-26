package lv.towerdefense.domain;

import ai.timefold.solver.core.api.domain.common.PlanningId;
import ai.timefold.solver.core.api.domain.entity.PlanningEntity;
import ai.timefold.solver.core.api.domain.variable.PlanningVariable;

/**
 * One tower slot. The number of slots equals {@code maxTowers}; each slot holds exactly one {@link TowerOption}
 * (possibly {@link TowerOption#EMPTY}).
 * <p>
 * Timefold planning entity: the solver changes only {@link #option}. The variable must always be assigned
 * ({@code allowsUnassigned = false}, the default); "no tower" is expressed by {@link TowerOption#EMPTY}.
 */
@PlanningEntity
public class TowerPlacement {

    @PlanningId
    private String id;

    @PlanningVariable
    private TowerOption option;

    public TowerPlacement() {
    }

    public TowerPlacement(String id) {
        this.id = id;
    }

    public TowerPlacement(String id, TowerOption option) {
        this.id = id;
        this.option = option;
    }

    public String getId() {
        return id;
    }

    public TowerOption getOption() {
        return option;
    }

    public void setOption(TowerOption option) {
        this.option = option;
    }

    /** Id of the occupied cell, or {@code null} if the slot is unassigned or {@link TowerOption#EMPTY}. */
    public String getCellId() {
        return isActive() ? option.getCell().id() : null;
    }

    /** Price of the built tower; {@code 0} if the slot is unassigned or {@link TowerOption#EMPTY}. */
    public int getPrice() {
        return isActive() ? option.getPrice() : 0;
    }

    /** True if a real tower is built in this slot (assigned and not {@link TowerOption#EMPTY}). */
    public boolean isActive() {
        return option != null && !option.isEmpty();
    }

    @Override
    public String toString() {
        return id + "=" + option;
    }
}
