package lv.towerdefense.simulation;

import lv.towerdefense.domain.Position;
import lv.towerdefense.domain.Route;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class RoutePathTest {

    // east, then south around the corner (2,0)
    private final RoutePath path = new RoutePath(new Route("r", List.of(
            new Position(0, 0), new Position(1, 0), new Position(2, 0), new Position(2, 1), new Position(2, 2))));

    @Test
    void lengthIsTheNumberOfSegments() {
        assertThat(path.length()).isEqualTo(4.0);
        assertThat(new RoutePath(new Route("one", List.of(new Position(3, 3)))).length()).isZero();
    }

    @Test
    void positionInterpolatesAlongSegmentsAndAroundCorners() {
        assertThat(path.positionAt(0.5)).containsExactly(new double[]{0.5, 0.0}, within(1e-12));
        assertThat(path.positionAt(2.0)).containsExactly(new double[]{2.0, 0.0}, within(1e-12));
        assertThat(path.positionAt(2.25)).containsExactly(new double[]{2.0, 0.25}, within(1e-12));
    }

    @Test
    void positionIsClampedToTheRoute() {
        assertThat(path.positionAt(-1)).containsExactly(0.0, 0.0);
        assertThat(path.positionAt(99)).containsExactly(2.0, 2.0);
    }
}
