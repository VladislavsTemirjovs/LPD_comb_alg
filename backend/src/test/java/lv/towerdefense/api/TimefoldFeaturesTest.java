package lv.towerdefense.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ai.timefold.solver.core.api.score.HardSoftScore;
import ai.timefold.solver.core.api.solver.SolutionManager;
import lv.towerdefense.domain.DefensePlan;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** License detection without a license: the Timefold "commercial feature" error is simulated with a stub. */
class TimefoldFeaturesTest {

    private static final String TIMEFOLD_MESSAGE = "A commercial feature \"Score analysis\" was requested but it "
            + "could not be loaded.";

    @SuppressWarnings("unchecked")
    private static SolutionManager<DefensePlan, HardSoftScore> throwing(RuntimeException e) {
        SolutionManager<DefensePlan, HardSoftScore> m = mock(SolutionManager.class);
        when(m.analyze(any(), any(), any())).thenThrow(e);
        return m;
    }

    @Test
    void recognisesTheCommercialFeatureErrorAlsoWhenWrapped() {
        assertThat(TimefoldFeatures.isCommercialFeatureError(new IllegalStateException(TIMEFOLD_MESSAGE))).isTrue();
        assertThat(TimefoldFeatures.isCommercialFeatureError(
                new RuntimeException("x", new IllegalStateException(TIMEFOLD_MESSAGE)))).isTrue();
        assertThat(TimefoldFeatures.isCommercialFeatureError(new IllegalStateException("other"))).isFalse();
        assertThat(TimefoldFeatures.isCommercialFeatureError(new IllegalArgumentException(TIMEFOLD_MESSAGE))).isFalse();
    }

    @Test
    void withoutALicenseTheProbeReportsNoScoreAnalysisAndAWarning() {
        var f = new TimefoldFeatures(throwing(new IllegalStateException(TIMEFOLD_MESSAGE)), new ScenarioCatalog());
        assertThat(f.info().scoreAnalysis()).isFalse();
        assertThat(f.info().message()).isEqualTo(TimefoldFeatures.NO_LICENSE).contains("license", "README");
        f.logAtStartup();   // logs the warning, must not throw
    }

    @Test
    void anotherProbeFailureIsReportedWithoutDetails() {
        var f = new TimefoldFeatures(throwing(new UnsupportedOperationException("secret detail")), new ScenarioCatalog());
        assertThat(f.info().scoreAnalysis()).isFalse();
        assertThat(f.info().message()).contains("UnsupportedOperationException").doesNotContain("secret detail");
    }

    @Test
    void layoutServiceTurnsTheErrorInto503() {
        var service = new LayoutService(new ScenarioCatalog(), throwing(new IllegalStateException(TIMEFOLD_MESSAGE)));
        var request = new LayoutService.LayoutRequest("xs-8x8", null, "S1", java.util.List.of("c2-3/cannon"),
                null, null, null, null);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.evaluate(request))
                .isInstanceOf(LicenseRequiredException.class);
        var response = new ApiErrors().licenseRequired(new LicenseRequiredException());
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(String.valueOf(response.getBody().get("error"))).contains("Timefold Enterprise license");
    }
}
