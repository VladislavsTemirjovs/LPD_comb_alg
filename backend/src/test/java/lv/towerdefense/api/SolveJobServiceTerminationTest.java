package lv.towerdefense.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.timefold.solver.core.config.solver.termination.TerminationCompositionStyle;
import ai.timefold.solver.core.config.solver.termination.TerminationConfig;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The optional move floor of a job's termination; no solver runs here. */
class SolveJobServiceTerminationTest {

    @Test
    void withoutAMoveFloorTheJobStopsOnTimeOnly() {
        TerminationConfig t = new SolveJobService(null, null, 0).termination(3, 2);
        assertThat(t.getSpentLimit()).isEqualTo(Duration.ofSeconds(3));
        assertThat(t.getUnimprovedSpentLimit()).isEqualTo(Duration.ofSeconds(2));
        assertThat(t.getMoveCountLimit()).isNull();
        assertThat(t.getTerminationConfigList()).isNullOrEmpty();
    }

    @Test
    void aMoveFloorIsAndedWithTheTimeLimits() {
        TerminationConfig t = new SolveJobService(null, null, 500).termination(3, 2);
        assertThat(t.getTerminationCompositionStyle()).isEqualTo(TerminationCompositionStyle.AND);
        assertThat(t.getTerminationConfigList()).hasSize(2);
        TerminationConfig time = t.getTerminationConfigList().get(0);
        assertThat(time.getSpentLimit()).isEqualTo(Duration.ofSeconds(3));
        assertThat(time.getUnimprovedSpentLimit()).isEqualTo(Duration.ofSeconds(2));
        assertThat(time.getTerminationCompositionStyle()).isNotEqualTo(TerminationCompositionStyle.AND);
        assertThat(t.getTerminationConfigList().get(1).getMoveCountLimit()).isEqualTo(500L);
    }

    @Test
    void aNegativeMoveFloorIsRejected() {
        assertThatThrownBy(() -> new SolveJobService(null, null, -1))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
