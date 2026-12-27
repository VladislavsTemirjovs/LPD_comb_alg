package lv.towerdefense.simulation;

import lv.towerdefense.domain.EnemyType;

/** Mutable state of one enemy during a run (package-private, owned by {@link BattleSimulator}). */
final class EnemyState {

    final int id;
    final int wave;
    final EnemyType type;
    final RoutePath path;
    final double maxHp;
    double hp;
    double distance;
    double x;
    double y;
    boolean alive = true;
    /** Active Ice slow: speed factor {@code 1 − slowFraction} for {@code slowTicks} more movement ticks. */
    double slowFraction;
    int slowTicks;

    EnemyState(int id, int wave, EnemyType type, RoutePath path, double hp) {
        this.id = id;
        this.wave = wave;
        this.type = type;
        this.path = path;
        this.maxHp = hp;
        this.hp = hp;
        updatePosition();
    }

    double remaining() {
        return path.length() - distance;
    }

    void updatePosition() {
        double[] p = path.positionAt(distance);
        x = p[0];
        y = p[1];
    }
}
