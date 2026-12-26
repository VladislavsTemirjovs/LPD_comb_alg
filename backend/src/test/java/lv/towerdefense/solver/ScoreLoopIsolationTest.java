package lv.towerdefense.solver;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A6: proves that the score rules do no geometry or battle simulation during solving.
 * <p>
 * The compiled {@link DefenseConstraintProvider} class (including the lambdas of every constraint, which the
 * compiler puts in the same class file) must not reference the evaluation or scenario packages. Score rules can
 * therefore only read values that were precomputed before solving (e.g. {@code TowerOption.getRouteCoverage()}).
 */
class ScoreLoopIsolationTest {

    @Test
    void constraintProviderDoesNotReferenceEvaluationCode() throws IOException {
        String classFile = readClassFile(DefenseConstraintProvider.class);

        assertThat(classFile).contains("lv/towerdefense/domain/TowerPlacement");
        assertThat(classFile).doesNotContain("lv/towerdefense/evaluation");
        assertThat(classFile).doesNotContain("lv/towerdefense/scenario");
    }

    private static String readClassFile(Class<?> type) throws IOException {
        String resource = type.getName().replace('.', '/') + ".class";
        try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
            assertThat(in).as(resource).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
    }
}
